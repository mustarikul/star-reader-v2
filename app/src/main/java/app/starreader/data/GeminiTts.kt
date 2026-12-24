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
 * Streaming Gemini TTS client using the v1beta Interactions API (SSE) with structured
 * `speech_metadata` annotations so the delivery style is never spoken aloud.
 *
 * Model chain (strictly controlled by Narrator):
 *   1. `gemini-3.8-flash-tts` (primary)
 *   2. `gemini-3.8-flash-lite-tts` (fallback when primary is rate-limited/exhausted)
 */
object GeminiTts {
    const val PRIMARY_MODEL = "gemini-3.8-flash-tts"
    const val FALLBACK_MODEL = "gemini-3.8-flash-lite-tts"
    val MODEL_CHAIN: List<String> = listOf(PRIMARY_MODEL, FALLBACK_MODEL)

    const val DEFAULT_VOICE = "Charon"
    const val STYLE_INSTRUCTION = "Read in a calm, neutral news broadcast tone"
    const val DEFAULT_SAMPLE_RATE = 24_000

    private const val INTERACTIONS_ENDPOINT =
        "https://generativelanguage.googleapis.com/v1beta/interactions"
    private val RATE_RE = Regex("rate=(\\d{4,6})", RegexOption.IGNORE_CASE)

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

    fun modelShortLabel(model: String): String = when (model) {
        PRIMARY_MODEL -> "Flash TTS"
        FALLBACK_MODEL -> "Flash Lite TTS"
        else -> "Gemini TTS"
    }

    /** Thrown when a specific Gemini TTS model hits HTTP 429 (RPM/TPM/RPD). */
    class QuotaExhaustedException(
        val code: Int,
        val isDaily: Boolean,
        override val message: String,
    ) : IOException(message)

    /** Thrown when both Flash TTS and Flash Lite TTS are rate-limited / exhausted. */
    class AllModelsExhaustedException(
        val isDaily: Boolean,
        override val message: String,
    ) : IOException(message)

    /**
     * Streams decoded little-endian 16-bit mono PCM chunks for [text] using the specified [model].
     */
    fun streamSpeech(
        apiKey: String,
        text: String,
        voiceName: String,
        model: String = PRIMARY_MODEL,
        isCancelled: () -> Boolean,
        onConnectionReady: (HttpURLConnection) -> Unit = {},
        onPcmChunk: (pcm: ByteArray, sampleRate: Int) -> Unit,
    ) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return

        val payload = JSONObject()
            .put("model", model)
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
            model = model,
            isCancelled = isCancelled,
            onConnectionReady = onConnectionReady,
            onPcmChunk = onPcmChunk,
        )
    }

    private fun streamSse(
        endpoint: String,
        apiKey: String,
        payload: JSONObject,
        model: String,
        isCancelled: () -> Boolean,
        onConnectionReady: (HttpURLConnection) -> Unit,
        onPcmChunk: (pcm: ByteArray, sampleRate: Int) -> Unit,
    ) {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 12_000
            readTimeout = 90_000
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
                val msg = errorMessage(code, errBody, model)
                if (code == 429) {
                    throw QuotaExhaustedException(code, Gemini.isDailyQuotaError(errBody), msg)
                }
                throw IOException(msg)
            }

            fun handleEvent(json: String) {
                if (json.isBlank() || json == "[DONE]" || isCancelled()) return
                val pair = extractInteractionPcm(json) ?: return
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
                throw IOException("Gemini returned no audio for this article.")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun extractInteractionPcm(jsonStr: String): Pair<ByteArray, Int>? {
        val root = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null
        val eventType = root.optString("event_type")
        if (eventType == "error") {
            val rawErr = root.optJSONObject("error")?.toString().orEmpty()
            val msg = root.optJSONObject("error")?.optString("message")
                ?.takeIf { it.isNotBlank() }
                ?: "Gemini speech stream returned an error."
            if (rawErr.contains("429") || msg.contains("rate", ignoreCase = true) || msg.contains("quota", ignoreCase = true)) {
                throw QuotaExhaustedException(429, Gemini.isDailyQuotaError(rawErr + " " + msg), msg)
            }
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

    private fun errorMessage(code: Int, body: String, model: String): String {
        val detail = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }
            .getOrNull()?.takeIf { it.isNotBlank() }
        val label = modelShortLabel(model)
        return when {
            code == 400 && detail?.contains("API key", ignoreCase = true) == true ->
                "Gemini rejected the API key."
            code == 401 || code == 403 ->
                "Gemini key isn\u2019t authorized for speech (error $code)."
            code == 429 && Gemini.isDailyQuotaError(body) ->
                "$label daily limit reached."
            code == 429 ->
                "$label rate limit reached."
            else -> detail ?: "$label returned error $code."
        }
    }
}
