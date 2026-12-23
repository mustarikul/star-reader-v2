package app.starreader.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Minimal, fast Gemini API client (generateContent over HTTPS). The key travels in a header, never in the URL. */
object Gemini {
    const val DEFAULT_MODEL = "gemini-helium"

    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/"
    // Keep the prompt crisp so time-to-first-token stays fast on mobile networks.
    private const val MAX_CHARS = 7_500

    private const val SYSTEM = "You summarise news articles for a busy reader. " +
        "Use only facts stated in the article; never add outside knowledge. " +
        "Write plain text with no markdown, no asterisks and no headings. " +
        "Format exactly: first line is a single-sentence takeaway. Then a blank line. " +
        "Then 3 to 5 lines that each start with the bullet character \u2022 and a space, " +
        "giving the key facts (include names, numbers and dates). Then a blank line. " +
        "Then one final line starting with \"Why it matters: \" and one sentence. " +
        "Keep the whole answer under 120 words."

    suspend fun summarize(apiKey: String, model: String, title: String, blocks: List<Block>): String =
        withContext(Dispatchers.IO) {
            val activeModel = model.trim().ifBlank { DEFAULT_MODEL }
            val body = blocks.joinToString("\n") { if (it.bullet) "\u2022 ${it.text}" else it.text }.take(MAX_CHARS)
            try {
                requestSummary(apiKey.trim(), activeModel, title, body, disableThinking = true)
            } catch (e: IOException) {
                // Retry once without thinkingConfig if a user enters a custom model that rejects it.
                if (e.message?.contains("thinking", ignoreCase = true) == true) {
                    requestSummary(apiKey.trim(), activeModel, title, body, disableThinking = false)
                } else {
                    throw e
                }
            }
        }

    private fun requestSummary(
        apiKey: String,
        model: String,
        title: String,
        body: String,
        disableThinking: Boolean,
    ): String {
        val genConfig = JSONObject()
            .put("temperature", 0.25)
            .put("maxOutputTokens", 260)
        if (disableThinking) {
            genConfig.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
        }

        val payload = JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM))),
            )
            .put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", "Title: $title\n\n$body")),
                        ),
                ),
            )
            .put("generationConfig", genConfig)

        val conn = (URL(ENDPOINT + model + ":generateContent").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 25_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-goog-api-key", apiKey)
        }
        try {
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IOException(errorMessage(code, text))
            return parse(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(json: String): String {
        val root = JSONObject(json)
        val parts = root.optJSONArray("candidates")
            ?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
        val text = buildString {
            if (parts != null) for (i in 0 until parts.length()) append(parts.getJSONObject(i).optString("text"))
        }.trim()
        if (text.isEmpty()) {
            val block = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            throw IOException(
                if (block.isNotEmpty()) "Gemini declined to summarise this article ($block)."
                else "Gemini returned an empty answer. Try again.",
            )
        }
        return text
    }

    private fun errorMessage(code: Int, body: String): String {
        val detail = runCatching { JSONObject(body).getJSONObject("error").getString("message") }.getOrNull()
        return when {
            code == 400 && detail?.contains("API key", ignoreCase = true) == true ->
                "Gemini rejected the API key. Check it and try again."
            code == 401 || code == 403 -> "Gemini says this key can\u2019t be used (error $code). Check the key."
            code == 404 -> "Gemini doesn\u2019t know the model \u201C$detail\u201D. Change the model name in the key settings."
            code == 429 -> "Gemini\u2019s rate limit was reached. Wait a minute and try again."
            code >= 500 -> "Gemini is busy right now (error $code). Try again shortly."
            else -> detail ?: "Gemini returned error $code."
        }
    }
}
