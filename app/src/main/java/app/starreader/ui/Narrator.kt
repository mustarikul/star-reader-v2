package app.starreader.ui

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import app.starreader.data.ArticleDetail
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

enum class NarrationStatus { Idle, Playing, Paused }

data class NarrationState(
    val status: NarrationStatus = NarrationStatus.Idle,
    /** Index of the block being read; -1 is the headline. */
    val index: Int = -1,
    val rate: Float = 1f,
    val ready: Boolean = false,
    val voiceLabel: String = "",
    /** No text-to-speech engine or English voice on this phone. */
    val unavailable: Boolean = false,
)

/**
 * Reads an article aloud with the phone's text-to-speech engine, tuned to sound as natural as
 * the engine allows: it picks the highest-quality English voice installed, speaks paragraph by
 * paragraph (never one long run), leaves human-length pauses between headline, headings,
 * bullets and paragraphs, and expands things engines mangle ("Tk 5cr" -> "taka 5 crore").
 */
class Narrator(context: Context, private val prefs: SharedPreferences) {
    private data class Item(val text: String, val block: Int, val pauseMs: Long)

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(AudioManager::class.java)
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val _state = MutableStateFlow(NarrationState(rate = prefs.getFloat("tts_rate", 1f)))
    val state: StateFlow<NarrationState> = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    private var voices: List<Voice> = emptyList()
    private var currentVoice: Voice? = null
    private var items: List<Item> = emptyList()
    private var loadedUrl: String? = null
    private var focus: AudioFocusRequest? = null

    /** Item to (re)start from; moves as speech progresses. */
    @Volatile private var cursor = 0

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            val id = utteranceId ?: return
            if (!id.startsWith("u")) return
            val i = id.substring(1).toIntOrNull() ?: return
            cursor = i
            _state.update { it.copy(index = items.getOrNull(i)?.block ?: it.index) }
        }

        override fun onDone(utteranceId: String?) {
            if (utteranceId == "end") main.post { finish() }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            main.post { pause() }
        }
    }

    init {
        tts = TextToSpeech(app) { status ->
            main.post {
                val t = tts
                if (status != TextToSpeech.SUCCESS || t == null) {
                    _state.update { it.copy(unavailable = true) }
                } else {
                    onReady(t)
                }
            }
        }
    }

    // ---------- Setup ----------

    private fun onReady(t: TextToSpeech) {
        t.setAudioAttributes(attrs)
        t.setOnUtteranceProgressListener(listener)
        voices = pickVoices(t)
        if (voices.isNotEmpty()) {
            val saved = prefs.getString("tts_voice", null)
            applyVoice(t, voices.firstOrNull { it.name == saved } ?: voices.first())
        } else {
            // Engine does not list voices: fall back to its default English.
            var r = t.setLanguage(Locale.UK)
            if (r < TextToSpeech.LANG_AVAILABLE) r = t.setLanguage(Locale.US)
            if (r < TextToSpeech.LANG_AVAILABLE) {
                _state.update { it.copy(unavailable = true) }
                return
            }
            _state.update { it.copy(voiceLabel = "Default voice") }
        }
        t.setSpeechRate(_state.value.rate)
        _state.update { it.copy(ready = true) }
    }

    /** Best quality first; ties prefer British, Indian, then US English. */
    private fun pickVoices(t: TextToSpeech): List<Voice> {
        val all = try {
            t.voices ?: emptySet()
        } catch (e: Exception) {
            emptySet()
        }
        fun rank(l: Locale) = when (l.country) {
            "GB" -> 0
            "IN" -> 1
            "US" -> 2
            "AU" -> 3
            else -> 4
        }
        return all
            .filter { it.locale.language == "en" }
            .filter { !(it.features ?: emptySet<String>()).contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .sortedWith(compareByDescending<Voice> { it.quality }.thenBy { rank(it.locale) }.thenBy { it.name })
    }

    private fun label(v: Voice): String {
        val place = v.locale.displayCountry.ifBlank { v.locale.language.uppercase() }
        return "$place ${voices.indexOf(v) + 1}/${voices.size}"
    }

    private fun applyVoice(t: TextToSpeech, v: Voice) {
        t.setVoice(v)
        currentVoice = v
        prefs.edit().putString("tts_voice", v.name).apply()
        _state.update { it.copy(voiceLabel = label(v)) }
    }

    // ---------- Content ----------

    /** Prepares an article for reading. Opening a different article stops any narration. */
    fun load(detail: ArticleDetail) {
        if (loadedUrl == detail.url && items.isNotEmpty()) return
        stop()
        loadedUrl = detail.url
        val out = ArrayList<Item>()
        out += Item(speakable(detail.title), -1, 750L)
        detail.blocks.forEachIndexed { bi, b ->
            val pause = when {
                b.heading -> 500L
                b.bullet -> 260L
                else -> 420L
            }
            val chunks = chunk(speakable(b.text))
            chunks.forEachIndexed { ci, c ->
                out += Item(c, bi, if (ci == chunks.lastIndex) pause else 90L)
            }
        }
        items = out
    }

    private fun speakable(raw: String): String {
        var t = raw
        t = Regex("https?://\\S+").replace(t, " ")
        t = Regex("\\bTk\\.?\\s?(\\d)").replace(t, "taka \$1")
        t = Regex("\\bRs\\.?\\s?(\\d)").replace(t, "rupees \$1")
        t = Regex("(\\d)\\s?cr\\b").replace(t, "\$1 crore")
        t = Regex("\\bvs\\.?\\s").replace(t, "versus ")
        t = t.replace("&", " and ").replace("\u2014", ", ").replace("\u2013", " to ")
        return Regex("\\s+").replace(t, " ").trim()
    }

    /** Sentences are packed into chunks of at most ~500 characters. */
    private fun chunk(text: String): List<String> {
        if (text.length <= 500) return listOf(text)
        val out = ArrayList<String>()
        var cur = StringBuilder()
        for (s in text.split(Regex("(?<=[.!?])\\s+"))) {
            if (cur.isNotEmpty() && cur.length + s.length > 500) {
                out += cur.toString().trim()
                cur = StringBuilder()
            }
            cur.append(s).append(' ')
        }
        if (cur.isNotBlank()) out += cur.toString().trim()
        return out
    }

    // ---------- Controls ----------

    fun play() {
        if (!_state.value.ready || items.isEmpty()) return
        requestFocus()
        _state.update { it.copy(status = NarrationStatus.Playing) }
        speakFrom(cursor.coerceIn(0, items.size - 1))
    }

    fun pause() {
        if (_state.value.status != NarrationStatus.Playing) return
        tts?.stop()
        abandonFocus()
        _state.update { it.copy(status = NarrationStatus.Paused) }
    }

    fun toggle() {
        if (_state.value.status == NarrationStatus.Playing) pause() else play()
    }

    fun next() = jump(forward = true)

    fun previous() = jump(forward = false)

    private fun jump(forward: Boolean) {
        if (items.isEmpty()) return
        val currentBlock = items.getOrNull(cursor)?.block ?: -1
        var target = if (forward) {
            items.indexOfFirst { it.block > currentBlock }
        } else {
            val prevBlock = items.map { it.block }.filter { it < currentBlock }.maxOrNull() ?: -1
            items.indexOfFirst { it.block == prevBlock }
        }
        if (target < 0) {
            if (forward) {
                stop()
                return
            }
            target = 0
        }
        cursor = target
        _state.update { it.copy(index = items[target].block) }
        if (_state.value.status == NarrationStatus.Playing) speakFrom(target)
    }

    fun stop() {
        tts?.stop()
        abandonFocus()
        cursor = 0
        _state.update { it.copy(status = NarrationStatus.Idle, index = -1) }
    }

    fun cycleRate() {
        val steps = listOf(0.85f, 1.0f, 1.15f, 1.3f, 1.5f)
        val cur = _state.value.rate
        val i = steps.indexOfFirst { it > cur + 0.001f }
        val next = if (i < 0) steps.first() else steps[i]
        prefs.edit().putFloat("tts_rate", next).apply()
        _state.update { it.copy(rate = next) }
        if (_state.value.status == NarrationStatus.Playing) speakFrom(cursor)
    }

    fun cycleVoice() {
        val t = tts ?: return
        if (voices.size < 2) return
        val i = voices.indexOfFirst { it.name == currentVoice?.name }
        applyVoice(t, voices[(i + 1) % voices.size])
        if (_state.value.status == NarrationStatus.Playing) speakFrom(cursor)
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        abandonFocus()
    }

    // ---------- Internals ----------

    private fun speakFrom(start: Int) {
        val t = tts ?: return
        if (items.isEmpty()) return
        t.stop()
        t.setSpeechRate(_state.value.rate)
        for (i in start until items.size) {
            t.speak(items[i].text, TextToSpeech.QUEUE_ADD, null, "u$i")
            t.playSilentUtterance(items[i].pauseMs, TextToSpeech.QUEUE_ADD, "s$i")
        }
        t.playSilentUtterance(1L, TextToSpeech.QUEUE_ADD, "end")
    }

    private fun finish() {
        abandonFocus()
        cursor = 0
        _state.update { it.copy(status = NarrationStatus.Idle, index = -1) }
    }

    private fun requestFocus() {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener(focusListener, main)
            .build()
        focus = req
        audio?.requestAudioFocus(req)
    }

    private fun abandonFocus() {
        focus?.let { audio?.abandonAudioFocusRequest(it) }
        focus = null
    }
}
