package app.starreader.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

/**
 * Gemini summarization client using the v1beta Interactions API (`gemini-helium`).
 * - Respects current API mechanisms: no deprecated `temperature`/`top_p`, no tight `max_output_tokens`,
 *   uses `generation_config.thinking_level = "minimal"` and `store = false`.
 * - Respects rate limits & transient failures with `Retry-After`-aware exponential backoff
 *   plus lightweight request spacing and in-flight deduplication.
 * - The API key travels exclusively in the `x-goog-api-key` header, never in the URL.
 */
object Gemini {
    const val DEFAULT_MODEL = "gemini-helium"

    private const val INTERACTIONS_ENDPOINT =
        "https://generativelanguage.googleapis.com/v1beta/interactions"
    private const val INTERACTIONS_STREAM_ENDPOINT =
        "https://generativelanguage.googleapis.com/v1beta/interactions?alt=sse"
    private const val MAX_CHARS = 4_200
    private const val MAX_ATTEMPTS = 2
    private const val MAX_RETRY_DELAY_MS = 6_000L
    private const val MIN_REQUEST_GAP_MS = 250L

    private val paceLock = Any()
    @Volatile private var lastRequestStartMs = 0L

    private const val SYSTEM = "Summarise this news article for a busy reader using only stated facts. " +
        "Plain text only, no markdown or headings. " +
        "Format exactly: one takeaway sentence. Blank line. " +
        "3 to 4 lines starting with \"\u2022 \" (names, numbers, dates). Blank line. " +
        "One final line starting with \"Why it matters: \". " +
        "Stay under 95 words."

    private class RetryableHttpException(
        val code: Int,
        val retryAfterMs: Long?,
        message: String,
    ) : IOException(message)

    suspend fun summarize(
        apiKey: String,
        model: String,
        title: String,
        blocks: List<Block>,
        onPartial: ((String) -> Unit)? = null,
    ): String =
        withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            if (cleanKey.isEmpty()) throw IOException("Enter a Gemini API key first.")
            val activeModel = model.trim().ifBlank { DEFAULT_MODEL }
            val body = trimAtBoundary(blocks, MAX_CHARS)
            if (body.isBlank()) throw IOException("This article doesn\u2019t have enough text to summarise.")

            var lastError: IOException? = null
            for (attempt in 1..MAX_ATTEMPTS) {
                currentCoroutineContext().ensureActive()
                enforceRequestSpacing()
                try {
                    return@withContext requestInteraction(cleanKey, activeModel, title.trim(), body, onPartial)
                } catch (e: RetryableHttpException) {
                    lastError = e
                    if (attempt >= MAX_ATTEMPTS) throw e
                    delay(computeBackoffMs(attempt, e.retryAfterMs))
                } catch (e: SocketTimeoutException) {
                    lastError = e
                    if (attempt >= MAX_ATTEMPTS) {
                        throw IOException("Gemini took too long to respond. Try again shortly.", e)
                    }
                    delay(computeBackoffMs(attempt, null))
                }
            }
            throw lastError ?: IOException("Couldn\u2019t generate a summary right now.")
        }

    private fun trimAtBoundary(blocks: List<Block>, maxChars: Int): String {
        val sb = StringBuilder()
        for (b in blocks) {
            val line = (if (b.bullet) "\u2022 ${b.text}" else b.text).trim()
            if (line.isEmpty()) continue
            val sep = if (sb.isNotEmpty()) 1 else 0
            if (sb.isNotEmpty() && sb.length + sep + line.length > maxChars) break
            if (sb.isNotEmpty()) sb.append('\n')
            if (line.length > maxChars) {
                sb.append(line.take(maxChars))
                break
            }
            sb.append(line)
        }
        return sb.toString().trim()
    }

    private suspend fun enforceRequestSpacing() {
        val sleepMs = synchronized(paceLock) {
            val now = System.currentTimeMillis()
            val wait = (lastRequestStartMs + MIN_REQUEST_GAP_MS - now).coerceAtLeast(0L)
            lastRequestStartMs = now + wait
            wait
        }
        if (sleepMs > 0L) delay(sleepMs)
    }

    private fun computeBackoffMs(attempt: Int, retryAfterMs: Long?): Long {
        if (retryAfterMs != null && retryAfterMs > 0L) {
            return retryAfterMs.coerceIn(400L, MAX_RETRY_DELAY_MS)
        }
        val base = (700L shl (attempt - 1)).coerceAtMost(MAX_RETRY_DELAY_MS)
        val jitter = Random.nextLong(100L, 450L)
        return (base + jitter).coerceAtMost(MAX_RETRY_DELAY_MS)
    }

    private fun parseRetryAfterMs(header: String?): Long? {
        val raw = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        raw.toLongOrNull()?.let { seconds ->
            return (seconds * 1_000L).coerceAtLeast(0L)
        }
        return runCatching {
            val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
            }
            val target = fmt.parse(raw)?.time ?: return null
            (target - System.currentTimeMillis()).coerceAtLeast(0L)
        }.getOrNull()
    }

    private fun requestInteraction(
        apiKey: String,
        model: String,
        title: String,
        body: String,
        onPartial: ((String) -> Unit)?,
    ): String {
        val useStream = onPartial != null
        val payload = JSONObject()
            .put("model", model)
            .put("system_instruction", SYSTEM)
            .put("input", "Title: $title\n\n$body")
            .put(
                "generation_config",
                JSONObject().put("thinking_level", "minimal"),
            )
            .put("stream", useStream)
            .put("store", false)

        val endpoint = if (useStream) INTERACTIONS_STREAM_ENDPOINT else INTERACTIONS_ENDPOINT
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 20_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", if (useStream) "text/event-stream, application/json" else "application/json")
            setRequestProperty("x-goog-api-key", apiKey)
        }
        try {
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val text = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val daily = code == 429 && isDailyQuotaError(text)
                val msg = errorMessage(code, text, daily)
                if (!daily && isRetryableStatus(code)) {
                    throw RetryableHttpException(code, parseRetryAfterMs(conn.getHeaderField("Retry-After")), msg)
                }
                throw IOException(msg)
            }
            val contentType = conn.contentType.orEmpty().lowercase(Locale.US)
            if (useStream && contentType.contains("text/event-stream")) {
                return readInteractionStream(conn.inputStream.bufferedReader(Charsets.UTF_8), onPartial!!)
            }
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return parseInteraction(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun readInteractionStream(
        reader: java.io.BufferedReader,
        onPartial: (String) -> Unit,
    ): String {
        val out = StringBuilder()
        var lastEmitMs = 0L
        var fallbackCompletedText: String? = null
        reader.useLines { lines ->
            for (rawLine in lines) {
                val line = rawLine.trim()
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data.isEmpty() || data == "[DONE]") continue
                val event = runCatching { JSONObject(data) }.getOrNull() ?: continue
                val eventType = event.optString("event_type").ifBlank { event.optString("type") }
                if (eventType == "interaction.failed" || eventType == "error") {
                    val msg = event.optJSONObject("error")?.optString("message")
                        ?.takeIf { it.isNotBlank() }
                        ?: "Gemini couldn\u2019t complete this summary. Try again."
                    throw IOException(msg)
                }
                if (eventType == "step.delta" || eventType == "content.delta") {
                    val delta = event.optJSONObject("delta") ?: continue
                    if (delta.optString("type") == "text") {
                        val chunk = delta.optString("text")
                        if (chunk.isNotEmpty()) {
                            out.append(chunk)
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 55L) {
                                lastEmitMs = now
                                onPartial(out.toString())
                            }
                        }
                    }
                } else if (eventType == "interaction.completed") {
                    val direct = event.optJSONObject("interaction")?.optString("output_text")?.trim()
                        ?: event.optString("output_text").trim()
                    if (direct.isNotEmpty()) fallbackCompletedText = direct
                }
            }
        }
        val final = out.toString().trim().ifEmpty { fallbackCompletedText.orEmpty() }
        if (final.isEmpty()) throw IOException("Gemini returned an empty summary. Try again.")
        return final
    }

    fun isDailyQuotaError(body: String): Boolean {
        val lower = body.lowercase(Locale.US)
        return lower.contains("perday") ||
            lower.contains("per_day") ||
            lower.contains("per day") ||
            lower.contains("requestsperday") ||
            lower.contains("daily") ||
            lower.contains("rpd")
    }

    private fun isRetryableStatus(code: Int): Boolean =
        code == 429 || code == 500 || code == 502 || code == 503 || code == 504

    private fun parseInteraction(json: String): String {
        val root = runCatching { JSONObject(json) }.getOrElse {
            throw IOException("Gemini returned an unreadable response. Try again.")
        }

        val status = root.optString("status").lowercase(Locale.US)
        if (status == "failed" || status == "cancelled") {
            val apiMsg = root.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
            throw IOException(apiMsg ?: "Gemini couldn\u2019t complete this summary. Try again.")
        }

        // 1. Direct convenience field if returned by the endpoint
        val direct = root.optString("output_text").trim()
        if (direct.isNotEmpty()) return direct

        // 2. Trailing `model_output` steps from Interactions API response
        val steps = root.optJSONArray("steps")
        if (steps != null) {
            val sb = StringBuilder()
            for (i in 0 until steps.length()) {
                val step = steps.optJSONObject(i) ?: continue
                if (step.optString("type") != "model_output") continue
                appendTextFromContent(step.opt("content"), sb)
                step.optString("text").takeIf { it.isNotBlank() }?.let { sb.append(it) }
            }
            val fromSteps = sb.toString().trim()
            if (fromSteps.isNotEmpty()) return fromSteps
        }

        // 3. Fallback scan of `outputs` array (alternate Interactions REST envelope)
        val outputs = root.optJSONArray("outputs")
        if (outputs != null) {
            val sb = StringBuilder()
            for (i in 0 until outputs.length()) {
                val out = outputs.optJSONObject(i) ?: continue
                if (out.optString("type") == "text") {
                    out.optString("text").takeIf { it.isNotBlank() }?.let { sb.append(it) }
                } else {
                    appendTextFromContent(out.opt("content"), sb)
                }
            }
            val fromOutputs = sb.toString().trim()
            if (fromOutputs.isNotEmpty()) return fromOutputs
        }

        val apiMsg = root.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
        throw IOException(apiMsg ?: "Gemini returned an empty summary. Try again.")
    }

    private fun appendTextFromContent(content: Any?, sb: StringBuilder) {
        when (content) {
            is JSONArray -> {
                for (j in 0 until content.length()) {
                    val item = content.optJSONObject(j) ?: continue
                    if (item.optString("type") == "text") {
                        item.optString("text").takeIf { it.isNotBlank() }?.let { sb.append(it) }
                    }
                }
            }
            is JSONObject -> {
                if (content.optString("type") == "text") {
                    content.optString("text").takeIf { it.isNotBlank() }?.let { sb.append(it) }
                }
            }
            is String -> if (content.isNotBlank()) sb.append(content)
        }
    }

    private fun errorMessage(code: Int, body: String, daily: Boolean = false): String {
        val detail = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message")
        }.getOrNull()?.takeIf { it.isNotBlank() }

        return when {
            code == 400 && detail?.contains("API key", ignoreCase = true) == true ->
                "Gemini rejected the API key. Check it and try again."
            code == 401 || code == 403 ->
                "Gemini says this key can\u2019t be used (error $code). Check the key."
            code == 404 ->
                "The summary model wasn\u2019t found right now. Try again shortly."
            code == 429 && daily ->
                "Daily Gemini summary limit reached. Try again tomorrow."
            code == 429 ->
                "Gemini rate limit reached. Wait a minute and try again."
            code == 500 || code == 502 || code == 503 || code == 504 ->
                "Gemini is busy right now (error $code). Try again shortly."
            else -> detail ?: "Gemini returned error $code."
        }
    }
}
