package app.starreader.data

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class GeminiVoice(
    val name: String,
    val trait: String,
)

/**
 * Streaming Gemini 3.8 Flash TTS client using the v1beta Interactions API (SSE)
 * with structured `speech_metadata` annotations so the delivery tone is strictly
 * treated as metadata and never spoken aloud. Falls back cleanly to
 * `streamGenerateContent?alt=sse` (with only the article text in `contents`,
 * never prefixing the style prompt) if the interactions endpoint is unavailable.
 */
object GeminiTts {
    const val MODEL = "gemini-3.8-flash-tts"
    const val DEFAULT_VOICE = "Charon"
    const val STYLE_INSTRUCTION = "Read in a calm, neutral news broadcast tone"
    const val DEFAULT_SAMPLE_RATE = 24_000

    private const val INTERACTIONS_ENDPOINT =
        "https://generativelanguage.googleapis.com/v1beta/interactions"
    private const val STREAM_GENERATE_ENDPOINT =
        "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:streamGenerateContent?alt=sse"
    private val RATE_RE = Regex("rate=(\\d{4,6})", RegexOption.IGNORE_CASE)

    /** Curated Gemini TTS prebuilt voices suited for news narration. */
    val VOICES: List<GeminiVoice> = listOf(
        GeminiVoice("Charon", "Informative"),
        GeminiVoice("Kore", "Firm"),
        GeminiVoice("Zephyr", "Clear & bright"),
        GeminiVoice("Orus", "Calm & firm"),
        GeminiVoice("Iapetus", "Clear"),
        GeminiVoice("Erinome", "Articulate"),
        GeminiVoice("Schedar", "Even"),
        GeminiVoice("Sadaltager", "Knowledgeable"),
        GeminiVoice("Rasalgethi", "Broadcast"),
        GeminiVoice("Gacrux", "Mature"),
        GeminiVoice("Sulafat", "Warm"),
        GeminiVoice("Aoede", "Breezy"),
        GeminiVoice("Puck", "Upbeat"),
    )

    fun findVoice(name: String?): GeminiVoice =
        VOICES.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: VOICES.first()

    /**
     * Opens a streaming TTS session and delivers decoded little-endian 16-bit mono PCM chunks
     * as they arrive from Gemini. Returns when the stream completes or [isCancelled] becomes true.
     */
    fun streamSpeech(
        apiKey: String,
        text: String,
        voiceName: String,
        isCancelled: () -> Boolean,
        onConnectionReady: (HttpURLConnection) -> Unit = {},
        onPcmChunk: (pcm: ByteArray, sampleRate: Int) -> Unit,
    ) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return

        try {
            streamViaInteractions(
                apiKey = apiKey,
                cleanText = cleanText,
                voiceName = voiceName,
                isCancelled = isCancelled,
                onConnectionReady = onConnectionReady,
                onPcmChunk = onPcmChunk,
            )
            return
        } catch (e: HttpEndpointException) {
            // Only fall back to streamGenerateContent when the endpoint/schema itself isn't accepted.
            if (e.code != 404 && e.code != 400) throw e
        }

        if (isCancelled()) return
        streamViaGenerateContent(
            apiKey = apiKey,
            cleanText = cleanText,
            voiceName = voiceName,
            isCancelled = isCancelled,
            onConnectionReady = onConnectionReady,
            onPcmChunk = onPcmChunk,
        )
    }

    private fun streamViaInteractions(
        apiKey: String,
        cleanText: String,
        voiceName: String,
        isCancelled: () -> Boolean,
        onConnectionReady: (HttpURLConnection) -> Unit,
        onPcmChunk: (pcm: ByteArray, sampleRate: Int) -> Unit,
    ) {
        val payload = JSONObject()
            .put("model", MODEL)
            .put(
                "input",
                JSONArray().put(
                    JSONObject()
                        .put("type", "text")
                        .put("text", cleanText)
                        .put(
                            "annotations",
                            JSONArray().put(
                                JSONObject()
                                    .put("type", "speech_metadata")
                                    .put("style", STYLE_INSTRUCTION),
                            ),
                        ),
                ),
            )
            .put("response_format", JSONObject().put("type", "audio"))
            .put(
                "generation_config",
                JSONObject().put(
                    "speech_config",
                    JSONArray().put(
                        JSONObject()
                            .put("language", "en-US")
                            .put("voice", voiceName),
                    ),
                ),
            )
            .put("stream", true)
            .put("store", false)

        streamSse(
            endpoint = INTERACTIONS_ENDPOINT,
            apiKey = apiKey,
            payload = payload,
            isCancelled = isCancelled,
            onConnectionReady = onConnectionReady,
            extract = ::extractInteractionPcm,
            onPcmChunk = onPcmChunk,
        )
    }

    private fun streamViaGenerateContent(
        apiKey: String,
        cleanText: String,
        voiceName: String,
        isCancelled: () -> Boolean,
        onConnectionReady: (HttpURLConnection) -> Unit,
        onPcmChunk: (pcm: ByteArray, sampleRate: Int) -> Unit,
    ) {
        // Strictly send only the article text inside contents so instructions are never spoken aloud.
        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", cleanText)),
                        ),
                ),
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", voiceName),
                            ),
                        ),
                    ),
            )

        streamSse(
            endpoint = STREAM_GENERATE_ENDPOINT,
            apiKey = apiKey,
            payload = payload,
            isCancelled = isCancelled,
            onConnectionReady = onConnectionReady,
            extract = ::extractCandidatePcm,
            onPcmChunk = onPcmChunk,
        )
    }

    private fun streamSse(
        endpoint: String,
        apiKey: String,
        payload: JSONObject,
        isCancelled: () -> Boolean,
        onConnectionReady: (HttpURLConnection) -> Unit,
        extract: (String) -> Pair<ByteArray, Int>?,
        onPcmChunk: (pcm: ByteArray, sampleRate: Int) -> Unit,
    ) {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("x-goog-api-key", apiKey.trim())
        }
        onConnectionReady(conn)

        var sawAudio = false
        var checkedHeader = false
        var detectedRate = DEFAULT_SAMPLE_RATE

        try {
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                throw HttpEndpointException(code, errorMessage(code, errBody))
            }

            fun handleEvent(json: String) {
                if (json.isBlank() || json == "[DONE]" || isCancelled()) return
                val pair = extract(json) ?: return
                val (rawBytes, mimeRate) = pair
                if (mimeRate > 0) detectedRate = mimeRate
                val bytes = if (!checkedHeader) {
                    checkedHeader = true
                    stripWavHeaderIfPresent(rawBytes)
                } else {
                    rawBytes
                }
                if (bytes.isNotEmpty() && !isCancelled()) {
                    sawAudio = true
                    onPcmChunk(bytes, detectedRate)
                }
            }

            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                val dataBuffer = StringBuilder()
                while (!isCancelled()) {
                    val line = reader.readLine() ?: break
                    when {
                        line.startsWith("data:") -> {
                            dataBuffer.append(line.removePrefix("data:").trim())
                        }
                        line.isBlank() && dataBuffer.isNotEmpty() -> {
                            val json = dataBuffer.toString()
                            dataBuffer.setLength(0)
                            if (json == "[DONE]") break
                            handleEvent(json)
                        }
                    }
                }
                if (dataBuffer.isNotEmpty() && !isCancelled()) {
                    val json = dataBuffer.toString()
                    dataBuffer.setLength(0)
                    handleEvent(json)
                }
            }

            if (!sawAudio && !isCancelled()) {
                throw IOException("Gemini returned no audio for this paragraph.")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun extractInteractionPcm(jsonStr: String): Pair<ByteArray, Int>? {
        val root = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null
        val eventType = root.optString("event_type")
        if (eventType == "error") {
            val msg = root.optJSONObject("error")?.optString("message")
                ?.takeIf { it.isNotBlank() }
                ?: "Gemini speech stream returned an error."
            throw IOException(msg)
        }
        if (eventType != "step.delta") return null
        val delta = root.optJSONObject("delta") ?: return null
        if (delta.optString("type") != "audio") return null
        val b64 = delta.optString("data")
        if (b64.isBlank()) return null
        val mime = delta.optString("mime_type")
        val rate = RATE_RE.find(mime)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val decoded = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
        return if (decoded.isNotEmpty()) decoded to rate else null
    }

    private fun extractCandidatePcm(jsonStr: String): Pair<ByteArray, Int>? {
        val root = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null
        val parts = root.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?: return null

        var rate = 0
        val chunks = ArrayList<ByteArray>()
        var totalLen = 0
        for (i in 0 until parts.length()) {
            val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
            val b64 = inline.optString("data")
            if (b64.isBlank()) continue
            val mime = inline.optString("mimeType")
            RATE_RE.find(mime)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { rate = it }
            val decoded = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: continue
            if (decoded.isNotEmpty()) {
                chunks.add(decoded)
                totalLen += decoded.size
            }
        }
        if (totalLen == 0) return null
        if (chunks.size == 1) return chunks[0] to rate
        val merged = ByteArray(totalLen)
        var offset = 0
        for (c in chunks) {
            System.arraycopy(c, 0, merged, offset, c.size)
            offset += c.size
        }
        return merged to rate
    }

    private fun stripWavHeaderIfPresent(bytes: ByteArray): ByteArray {
        if (bytes.size > 44 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() &&
            bytes[11] == 'E'.code.toByte()
        ) {
            return bytes.copyOfRange(44, bytes.size)
        }
        return bytes
    }

    private class HttpEndpointException(val code: Int, message: String) : IOException(message)

    private fun errorMessage(code: Int, body: String): String {
        val detail = runCatching { JSONObject(body).getJSONObject("error").getString("message") }.getOrNull()
        return when {
            code == 400 && detail?.contains("API key", ignoreCase = true) == true ->
                "Gemini rejected the API key."
            code == 401 || code == 403 -> "Gemini key isn't authorized for speech (error $code)."
            code == 429 -> "Gemini speech rate limit reached."
            else -> detail ?: "Gemini speech returned error $code."
        }
    }
}
