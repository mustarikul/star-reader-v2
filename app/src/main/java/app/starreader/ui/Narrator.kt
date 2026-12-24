package app.starreader.ui

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import app.starreader.data.ArticleDetail
import app.starreader.data.GeminiTts
import app.starreader.data.TtsCache
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.util.LinkedHashMap
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

enum class NarrationStatus { Idle, Playing, Paused }

data class NarrationState(
    val status: NarrationStatus = NarrationStatus.Idle,
    /** Index of the block being read; -1 is the headline. */
    val index: Int = -1,
    val rate: Float = 1f,
    val ready: Boolean = false,
    val voiceLabel: String = "",
    val voiceTrait: String = "",
    val engineLabel: String = "Gemini · Flash TTS",
    /** Persisted engine choice: "gemini" (default) or "local". */
    val engine: String = "gemini",
    val buffering: Boolean = false,
    val notice: String? = null,
    /** True when both Flash TTS and Flash Lite TTS are exhausted/rate-limited. */
    val exhausted: Boolean = false,
    val usingGemini: Boolean = true,
    /** True when the current article already has cached audio on disk or in memory. */
    val cached: Boolean = false,
    /** No text-to-speech engine on this phone when on-device engine is selected. */
    val unavailable: Boolean = false,
)

/**
 * News narrator with:
 * - User-selectable engine: `"gemini"` (default) or `"local"` (on-device TextToSpeech).
 * - Whole-article single-request streaming (`MAX_BATCH_CHARS = 5_000`) to preserve quota
 *   and guarantee identical voice characteristics from first word to last.
 * - Zero-refetch seeking inside the single growing PCM buffer (never fires a second API call
 *   when pressing Previous/Next inside the same article).
 * - Persistent 48-hour disk cache (`TtsCache`) + in-memory LRU cache.
 * - Strict Gemini TTS model chain: `gemini-3.8-flash-tts` -> `gemini-3.8-flash-lite-tts` ->
 *   M3 Expressive exhausted notice (no silent fallback to on-device).
 */
class Narrator(context: Context, private val prefs: SharedPreferences) {
    companion object {
        const val ENGINE_GEMINI = "gemini"
        const val ENGINE_LOCAL = "local"

        /** Fits typical news articles (~350-750 words) in 1 single API request under 10K TPM. */
        private const val MAX_BATCH_CHARS = 5_000
        private const val MAX_RAM_CACHE_BYTES = 24 * 1024 * 1024
        private const val BYTES_PER_CHAR_ESTIMATE = 3_200L
        private const val REQUEST_DEBOUNCE_MS = 140L
    }

    private data class Item(val text: String, val block: Int, val pauseMs: Long)
    private data class BatchSegment(val itemIndex: Int, val block: Int, val startChar: Int, val endChar: Int)
    private data class Batch(val index: Int, val text: String, val segments: List<BatchSegment>)
    private data class CachedBatch(val pcm: ByteArray, val sampleRate: Int, val model: String)

    /**
     * Thread-safe growing PCM buffer shared between the single background download stream
     * and the playback thread so seeking jumps strictly inside one consistent voice recording.
     */
    private class LiveBatchBuffer(
        val batch: Batch,
        val cacheKey: String,
        val url: String,
        val voiceName: String,
        var sampleRate: Int,
        var model: String,
        initialPcm: ByteArray? = null,
        alreadyDone: Boolean = false,
    ) {
        private val lock = Object()
        private val stream = ByteArrayOutputStream(initialPcm?.size ?: 65_536)
        private var cachedFlat: ByteArray? = initialPcm
        private var done = alreadyDone
        private var error: Throwable? = null
        private var cancelled = false

        init {
            if (initialPcm != null && initialPcm.isNotEmpty()) {
                stream.write(initialPcm)
            }
        }

        fun append(bytes: ByteArray, newRate: Int, activeModel: String) {
            synchronized(lock) {
                if (cancelled) return
                sampleRate = newRate
                model = activeModel
                cachedFlat = null
                stream.write(bytes)
                lock.notifyAll()
            }
        }

        fun markDone(activeModel: String) {
            synchronized(lock) {
                model = activeModel
                done = true
                lock.notifyAll()
            }
        }

        fun markFailed(err: Throwable) {
            synchronized(lock) {
                error = err
                done = true
                lock.notifyAll()
            }
        }

        fun cancel() {
            synchronized(lock) {
                cancelled = true
                done = true
                lock.notifyAll()
            }
        }

        fun wake() {
            synchronized(lock) { lock.notifyAll() }
        }

        fun size(): Int = synchronized(lock) { cachedFlat?.size ?: stream.size() }
        fun isDone(): Boolean = synchronized(lock) { done }
        fun isCancelled(): Boolean = synchronized(lock) { cancelled }
        fun failure(): Throwable? = synchronized(lock) { error }

        fun snapshotBytes(): ByteArray = synchronized(lock) {
            val flat = cachedFlat ?: stream.toByteArray().also { cachedFlat = it }
            flat
        }

        /**
         * Reads up to [maxLen] bytes starting at [offset]. Returns:
         * - `> 0`: bytes read
         * - `0`: waiting for more bytes (caller should check pause/seek/cancel)
         * - `-1`: end of stream (done or failed)
         */
        fun readChunk(offset: Int, maxLen: Int, waitMs: Long = 120L): Pair<ByteArray?, Int> {
            synchronized(lock) {
                while (!cancelled) {
                    val flat = cachedFlat ?: stream.toByteArray().also { cachedFlat = it }
                    val avail = flat.size - offset
                    if (avail > 0) {
                        val len = minOf(maxLen, avail)
                        // Keep 16-bit PCM sample alignment
                        val evenLen = len and 1.inv()
                        if (evenLen > 0) {
                            return flat.copyOfRange(offset, offset + evenLen) to evenLen
                        }
                    }
                    if (done) return null to -1
                    try {
                        lock.wait(waitMs)
                    } catch (_: InterruptedException) {
                        return null to -1
                    }
                    if (cancelled) return null to -1
                    val updatedSize = cachedFlat?.size ?: stream.size()
                    if (updatedSize - offset <= 0 && !done) return null to 0
                }
                return null to -1
            }
        }
    }

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(AudioManager::class.java)
    private val fetchExecutor = Executors.newSingleThreadExecutor()
    private val playExecutor = Executors.newSingleThreadExecutor()
    private val diskCache = TtsCache(app)
    private val sessionSeq = AtomicInteger(0)
    private val fetchSeq = AtomicInteger(0)

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private var selectedEngine: String = normalizeEngine(prefs.getString("tts_engine", ENGINE_GEMINI))
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(
        NarrationState(rate = prefs.getFloat("tts_rate", 1f), engine = selectedEngine, usingGemini = selectedEngine == ENGINE_GEMINI),
    )
    val state: kotlinx.coroutines.flow.StateFlow<NarrationState> = _state

    private var tts: TextToSpeech? = null
    private var localVoices: List<Voice> = emptyList()
    private var currentLocalVoice: Voice? = null
    private var localReady = false

    private var geminiVoice = GeminiTts.findVoice(prefs.getString("gemini_tts_voice", GeminiTts.DEFAULT_VOICE))
    private var activeModelName: String = GeminiTts.PRIMARY_MODEL
    private var activeTrack: AudioTrack? = null
    private var activeConn: HttpURLConnection? = null
    private var activeBuffer: LiveBatchBuffer? = null
    private var activeBatchIdx: Int = -1
    private val pendingSeekOffset = AtomicInteger(-1)
    private var trackSampleRate = GeminiTts.DEFAULT_SAMPLE_RATE
    @Volatile private var pausedForGemini = false

    private var items: List<Item> = emptyList()
    private var batches: List<Batch> = emptyList()
    private val cacheLock = Any()
    private var cachedBytes = 0
    private val pcmCache = LinkedHashMap<String, CachedBatch>(16, 0.75f, true)
    private var loadedUrl: String? = null
    private var currentDetail: ArticleDetail? = null
    private var focus: AudioFocusRequest? = null

    private val mediaControls by lazy {
        ArticleMediaSession(
            app = app,
            onPlay = { play() },
            onPause = { pause() },
            onNext = { next() },
            onPrevious = { previous() },
            onStop = { stop() },
        )
    }

    @Volatile private var cursor = 0

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            val id = utteranceId ?: return
            if (!id.startsWith("u")) return
            val i = id.substring(1).toIntOrNull() ?: return
            cursor = i
            _state.update { it.copy(index = items.getOrNull(i)?.block ?: it.index, buffering = false) }
            syncMedia()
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
        refreshEngineBadge()
        fetchExecutor.execute { diskCache.prune() }
        tts = TextToSpeech(app) { status ->
            main.post {
                val t = tts
                if (status != TextToSpeech.SUCCESS || t == null) {
                    localReady = false
                    if (!usingGeminiEngine()) _state.update { it.copy(unavailable = true) }
                } else {
                    onLocalReady(t)
                }
            }
        }
    }

    private fun normalizeEngine(raw: String?): String =
        if (raw == ENGINE_LOCAL) ENGINE_LOCAL else ENGINE_GEMINI

    private fun hasGeminiKey(): Boolean = prefs.getString("gemini_key", "").orEmpty().trim().isNotBlank()
    private fun usingGeminiEngine(): Boolean = selectedEngine == ENGINE_GEMINI

    private fun isCurrentArticleCached(): Boolean {
        val url = loadedUrl ?: return false
        if (batches.isEmpty()) return false
        val key = "$url|${geminiVoice.name}|b0"
        if (cacheGet(key) != null) return true
        return diskCache.get(url, geminiVoice.name, 0) != null
    }

    private fun refreshEngineBadge() {
        val cachedNow = usingGeminiEngine() && isCurrentArticleCached()
        if (usingGeminiEngine()) {
            val shortModel = GeminiTts.modelShortLabel(activeModelName)
            _state.update {
                it.copy(
                    ready = true,
                    unavailable = false,
                    engine = ENGINE_GEMINI,
                    usingGemini = true,
                    cached = cachedNow,
                    engineLabel = "$shortModel · ${geminiVoice.name}",
                    voiceLabel = geminiVoice.name,
                    voiceTrait = geminiVoice.trait,
                )
            }
        } else {
            val lv = currentLocalVoice
            _state.update {
                it.copy(
                    ready = localReady,
                    unavailable = !localReady && tts != null,
                    engine = ENGINE_LOCAL,
                    usingGemini = false,
                    cached = false,
                    exhausted = false,
                    engineLabel = "On-device voice",
                    voiceLabel = lv?.let(::localLabel) ?: "Voice",
                    voiceTrait = "Device TTS",
                )
            }
        }
    }

    fun onApiKeyChanged() {
        main.post {
            _state.update { it.copy(notice = null, exhausted = false) }
            refreshEngineBadge()
        }
    }

    fun setEngine(engine: String) {
        val next = normalizeEngine(engine)
        if (next == selectedEngine) return
        selectedEngine = next
        prefs.edit().putString("tts_engine", next).apply()
        stop()
        _state.update { it.copy(notice = null, exhausted = false) }
        refreshEngineBadge()
    }

    fun dismissNotice() {
        _state.update { it.copy(notice = null, exhausted = false) }
    }

    fun audioCacheBytes(): Long = diskCache.totalSizeBytes()

    fun clearAudioCache(): Long {
        synchronized(cacheLock) {
            pcmCache.clear()
            cachedBytes = 0
        }
        diskCache.clear()
        main.post { refreshEngineBadge() }
        return 0L
    }

    // ---------- On-device setup ----------

    private fun onLocalReady(t: TextToSpeech) {
        t.setAudioAttributes(attrs)
        t.setOnUtteranceProgressListener(listener)
        localVoices = pickLocalVoices(t)
        if (localVoices.isNotEmpty()) {
            val saved = prefs.getString("tts_voice", null)
            applyLocalVoice(t, localVoices.firstOrNull { it.name == saved } ?: localVoices.first())
        } else {
            var r = t.setLanguage(Locale.UK)
            if (r < TextToSpeech.LANG_AVAILABLE) r = t.setLanguage(Locale.US)
            if (r < TextToSpeech.LANG_AVAILABLE) {
                localReady = false
                if (!usingGeminiEngine()) _state.update { it.copy(unavailable = true) }
                return
            }
        }
        t.setSpeechRate(_state.value.rate)
        localReady = true
        refreshEngineBadge()
    }

    private fun pickLocalVoices(t: TextToSpeech): List<Voice> {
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

    private fun localLabel(v: Voice): String {
        val place = v.locale.displayCountry.ifBlank { v.locale.language.uppercase() }
        return "$place ${localVoices.indexOf(v) + 1}/${localVoices.size}"
    }

    private fun applyLocalVoice(t: TextToSpeech, v: Voice) {
        t.setVoice(v)
        currentLocalVoice = v
        prefs.edit().putString("tts_voice", v.name).apply()
        if (!usingGeminiEngine()) {
            _state.update { it.copy(voiceLabel = localLabel(v), voiceTrait = "Device TTS") }
        }
    }

    // ---------- Content ----------

    fun load(detail: ArticleDetail) {
        if (loadedUrl == detail.url && items.isNotEmpty()) {
            currentDetail = detail
            return
        }
        stop()
        loadedUrl = detail.url
        currentDetail = detail
        val out = ArrayList<Item>()
        out += Item(speakable(detail.title), -1, 700L)
        detail.blocks.forEachIndexed { bi, b ->
            val pause = when {
                b.heading -> 480L
                b.bullet -> 260L
                else -> 380L
            }
            val chunks = chunk(speakable(b.text))
            chunks.forEachIndexed { ci, c ->
                out += Item(c, bi, if (ci == chunks.lastIndex) pause else 90L)
            }
        }
        items = out
        batches = buildBatches(out)
        activeModelName = GeminiTts.PRIMARY_MODEL
        refreshEngineBadge()
    }

    private fun buildBatches(all: List<Item>): List<Batch> {
        if (all.isEmpty()) return emptyList()
        val result = ArrayList<Batch>()
        var currentText = StringBuilder()
        var currentSegs = ArrayList<BatchSegment>()

        fun flush() {
            if (currentSegs.isEmpty()) return
            result += Batch(result.size, currentText.toString(), currentSegs)
            currentText = StringBuilder()
            currentSegs = ArrayList()
        }

        all.forEachIndexed { idx, item ->
            val sep = if (currentText.isNotEmpty()) 2 else 0
            if (currentSegs.isNotEmpty() && currentText.length + sep + item.text.length > MAX_BATCH_CHARS) {
                flush()
            }
            if (currentText.isNotEmpty()) currentText.append("\n\n")
            val startChar = currentText.length
            currentText.append(item.text)
            val endChar = currentText.length
            currentSegs += BatchSegment(idx, item.block, startChar, endChar)
        }
        flush()
        return result
    }

    private fun cacheGet(key: String): CachedBatch? = synchronized(cacheLock) { pcmCache[key] }

    private fun cachePut(key: String, value: CachedBatch) {
        if (value.pcm.isEmpty() || value.pcm.size > MAX_RAM_CACHE_BYTES) return
        synchronized(cacheLock) {
            val prev = pcmCache.put(key, value)
            if (prev != null) cachedBytes -= prev.pcm.size
            cachedBytes += value.pcm.size
            val iter = pcmCache.entries.iterator()
            while (cachedBytes > MAX_RAM_CACHE_BYTES && iter.hasNext()) {
                val eldest = iter.next()
                cachedBytes -= eldest.value.pcm.size
                iter.remove()
            }
        }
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

    private fun chunk(text: String): List<String> {
        if (text.length <= 520) return listOf(text)
        val out = ArrayList<String>()
        var cur = StringBuilder()
        for (s in text.split(Regex("(?<=[.!?])\\s+"))) {
            if (cur.isNotEmpty() && cur.length + s.length > 520) {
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
        if (items.isEmpty()) return
        refreshEngineBadge()

        if (usingGeminiEngine() && !hasGeminiKey()) {
            _state.update {
                it.copy(
                    status = NarrationStatus.Idle,
                    exhausted = false,
                    notice = "Add a Gemini API key in Settings, or switch Speech engine to On-device.",
                )
            }
            return
        }
        if (!usingGeminiEngine() && !localReady) return

        requestFocus()

        if (pausedForGemini && activeTrack != null && usingGeminiEngine()) {
            pausedForGemini = false
            runCatching {
                applyRateToTrack(activeTrack, _state.value.rate)
                activeTrack?.play()
            }
            _state.update { it.copy(status = NarrationStatus.Playing, buffering = false, exhausted = false) }
            syncMedia()
            return
        }

        _state.update { it.copy(status = NarrationStatus.Playing, notice = null, exhausted = false) }
        syncMedia()
        startFrom(cursor.coerceIn(0, items.size - 1))
    }

    fun pause() {
        if (_state.value.status != NarrationStatus.Playing) return
        if (usingGeminiEngine() && activeTrack != null) {
            pausedForGemini = true
            runCatching { activeTrack?.pause() }
        } else {
            cancelGeminiStream()
            tts?.stop()
        }
        abandonFocus()
        _state.update { it.copy(status = NarrationStatus.Paused, buffering = false) }
        syncMedia()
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
        syncMedia()

        if (!usingGeminiEngine()) {
            if (_state.value.status == NarrationStatus.Playing) speakLocalFrom(target)
            return
        }

        // Zero-refetch seek inside the single active Gemini buffer to keep voice 100% consistent!
        val buf = activeBuffer
        val targetBatchIdx = batches.indexOfFirst { b -> b.segments.any { it.itemIndex >= target } }.coerceAtLeast(0)
        if (buf != null && targetBatchIdx == activeBatchIdx && !buf.isCancelled() && buf.failure() == null) {
            val seg = buf.batch.segments.firstOrNull { it.itemIndex >= target } ?: buf.batch.segments.first()
            val ratio = if (buf.batch.text.isNotEmpty()) {
                seg.startChar.toFloat() / buf.batch.text.length.toFloat()
            } else 0f
            val totalEst = if (buf.isDone()) {
                buf.size().toLong()
            } else {
                maxOf(buf.size().toLong(), buf.batch.text.length.toLong() * BYTES_PER_CHAR_ESTIMATE)
            }
            val byteOffset = ((ratio * totalEst).toInt() and 1.inv()).coerceAtLeast(0)
            pendingSeekOffset.set(byteOffset)
            buf.wake()
            return
        }

        pausedForGemini = false
        if (_state.value.status == NarrationStatus.Playing) startFrom(target)
    }

    fun stop() {
        cancelGeminiStream()
        pausedForGemini = false
        tts?.stop()
        abandonFocus()
        cursor = 0
        _state.update { it.copy(status = NarrationStatus.Idle, index = -1, buffering = false, notice = null, exhausted = false) }
        dismissMedia()
    }

    fun cycleRate() {
        val steps = listOf(0.85f, 1.0f, 1.15f, 1.3f, 1.5f)
        val cur = _state.value.rate
        val i = steps.indexOfFirst { it > cur + 0.001f }
        val next = if (i < 0) steps.first() else steps[i]
        prefs.edit().putFloat("tts_rate", next).apply()
        _state.update { it.copy(rate = next) }
        if (usingGeminiEngine()) {
            activeTrack?.let { applyRateToTrack(it, next) }
        } else if (_state.value.status == NarrationStatus.Playing) {
            speakLocalFrom(cursor)
        }
    }

    fun cycleVoice() {
        if (usingGeminiEngine()) {
            val idx = GeminiTts.VOICES.indexOfFirst { it.name == geminiVoice.name }
            geminiVoice = GeminiTts.VOICES[(idx + 1) % GeminiTts.VOICES.size]
            prefs.edit().putString("gemini_tts_voice", geminiVoice.name).apply()
            pausedForGemini = false
            activeModelName = GeminiTts.PRIMARY_MODEL
            refreshEngineBadge()
            if (_state.value.status == NarrationStatus.Playing) {
                startFrom(cursor)
            } else {
                cancelGeminiStream()
            }
            return
        }

        val t = tts ?: return
        if (localVoices.size < 2) return
        val i = localVoices.indexOfFirst { it.name == currentLocalVoice?.name }
        applyLocalVoice(t, localVoices[(i + 1) % localVoices.size])
        if (_state.value.status == NarrationStatus.Playing) speakLocalFrom(cursor)
        else if (_state.value.status == NarrationStatus.Paused) syncMedia()
    }

    fun refreshMediaControl() {
        syncMedia()
    }

    fun shutdown() {
        cancelGeminiStream()
        mediaControls.release()
        fetchExecutor.shutdownNow()
        playExecutor.shutdownNow()
        tts?.stop()
        tts?.shutdown()
        tts = null
        abandonFocus()
    }

    // ---------- Routing ----------

    private fun startFrom(start: Int) {
        if (usingGeminiEngine()) {
            streamGeminiFrom(start)
        } else {
            speakLocalFrom(start)
        }
    }

    private fun streamGeminiFrom(start: Int) {
        cancelGeminiStream()
        tts?.stop()
        val key = prefs.getString("gemini_key", "").orEmpty().trim()
        if (key.isBlank()) {
            _state.update {
                it.copy(
                    status = NarrationStatus.Idle,
                    buffering = false,
                    exhausted = false,
                    notice = "Add a Gemini API key in Settings, or switch Speech engine to On-device.",
                )
            }
            dismissMedia()
            return
        }
        val mySeq = sessionSeq.incrementAndGet()
        val voiceName = geminiVoice.name
        val urlKey = loadedUrl.orEmpty()
        val batchSnapshot = batches.toList()
        if (batchSnapshot.isEmpty()) return
        val startBatchIdx = batchSnapshot.indexOfFirst { b ->
            b.segments.any { it.itemIndex >= start }
        }.coerceAtLeast(0)
        pausedForGemini = false
        pendingSeekOffset.set(-1)

        _state.update {
            it.copy(
                usingGemini = true,
                engine = ENGINE_GEMINI,
                engineLabel = "${GeminiTts.modelShortLabel(activeModelName)} · $voiceName",
                voiceLabel = voiceName,
                voiceTrait = geminiVoice.trait,
                buffering = true,
                exhausted = false,
                notice = null,
            )
        }

        playExecutor.execute {
            var trackRef: AudioTrack? = null
            try {
                var bIdx = startBatchIdx
                while (bIdx < batchSnapshot.size && sessionSeq.get() == mySeq) {
                    val batch = batchSnapshot[bIdx]
                    val targetItemIdx = if (bIdx == startBatchIdx) start else batch.segments.first().itemIndex
                    val firstSeg = batch.segments.firstOrNull { it.itemIndex >= targetItemIdx }
                        ?: batch.segments.first()
                    val cacheKey = "$urlKey|$voiceName|b$bIdx"

                    // 1. Check RAM cache, then persistent 48-hour disk cache
                    var buffer = getOrLoadCachedBuffer(cacheKey, urlKey, voiceName, bIdx, batch)
                    var fromCache = buffer != null

                    if (buffer == null) {
                        buffer = LiveBatchBuffer(
                            batch = batch,
                            cacheKey = cacheKey,
                            url = urlKey,
                            voiceName = voiceName,
                            sampleRate = GeminiTts.DEFAULT_SAMPLE_RATE,
                            model = GeminiTts.PRIMARY_MODEL,
                        )
                        startSingleBatchFetch(mySeq, key, buffer)
                    }

                    activeBatchIdx = bIdx
                    activeBuffer = buffer

                    if (fromCache) {
                        val cachedLabel = GeminiTts.modelShortLabel(buffer.model)
                        main.post {
                            if (sessionSeq.get() == mySeq) {
                                activeModelName = buffer.model
                                _state.update {
                                    it.copy(
                                        cached = true,
                                        buffering = false,
                                        engineLabel = "$cachedLabel · $voiceName",
                                    )
                                }
                            }
                        }
                    }

                    val startRatio = if (batch.text.isNotEmpty()) {
                        firstSeg.startChar.toFloat() / batch.text.length.toFloat()
                    } else 0f
                    val initTotal = if (fromCache) {
                        buffer.size().toLong()
                    } else {
                        maxOf(buffer.size().toLong(), batch.text.length.toLong() * BYTES_PER_CHAR_ESTIMATE)
                    }
                    var readOffset = if (bIdx == startBatchIdx && startRatio > 0f) {
                        ((startRatio * initTotal).toInt() and 1.inv()).coerceAtLeast(0)
                    } else {
                        0
                    }

                    cursor = firstSeg.itemIndex
                    var lastBlock = firstSeg.block
                    main.post {
                        if (sessionSeq.get() == mySeq) {
                            _state.update { it.copy(index = lastBlock, buffering = !fromCache && buffer.size() <= readOffset) }
                            syncMedia()
                        }
                    }

                    var firstAudioPlayed = false
                    while (sessionSeq.get() == mySeq) {
                        waitWhilePaused(mySeq)
                        if (sessionSeq.get() != mySeq) return@execute

                        // Handle zero-refetch seek inside this exact batch buffer
                        val seekTo = pendingSeekOffset.getAndSet(-1)
                        if (seekTo >= 0) {
                            readOffset = seekTo and 1.inv()
                            runCatching {
                                trackRef?.pause()
                                trackRef?.flush()
                                trackRef?.play()
                            }
                            if (buffer.size() <= readOffset && !buffer.isDone()) {
                                main.post {
                                    if (sessionSeq.get() == mySeq) {
                                        _state.update { it.copy(buffering = true) }
                                    }
                                }
                            }
                            continue
                        }

                        val (chunk, status) = buffer.readChunk(readOffset, 8192)
                        if (sessionSeq.get() != mySeq) return@execute
                        if (status == -1) {
                            buffer.failure()?.let { throw it }
                            break
                        }
                        if (status == 0 || chunk == null) {
                            if (firstAudioPlayed) {
                                main.post {
                                    if (sessionSeq.get() == mySeq && !_state.value.buffering) {
                                        _state.update { it.copy(buffering = true) }
                                    }
                                }
                            }
                            continue
                        }

                        val sr = buffer.sampleRate
                        if (trackRef == null || sr != trackSampleRate) {
                            releaseTrack(trackRef)
                            trackSampleRate = sr
                            trackRef = createTrack(sr)
                            activeTrack = trackRef
                            applyRateToTrack(trackRef, _state.value.rate)
                            trackRef?.play()
                        }

                        if (!firstAudioPlayed || _state.value.buffering) {
                            firstAudioPlayed = true
                            main.post {
                                if (sessionSeq.get() == mySeq) {
                                    _state.update { it.copy(buffering = false) }
                                    syncMedia()
                                }
                            }
                        }

                        var posInChunk = 0
                        while (posInChunk < chunk.size && sessionSeq.get() == mySeq) {
                            if (pendingSeekOffset.get() >= 0) break
                            waitWhilePaused(mySeq)
                            if (sessionSeq.get() != mySeq) return@execute
                            val t = trackRef ?: break
                            val written = t.write(chunk, posInChunk, chunk.size - posInChunk, AudioTrack.WRITE_BLOCKING)
                            if (written <= 0) break
                            posInChunk += written
                            readOffset += written

                            val totalEst = if (buffer.isDone()) {
                                buffer.size().toLong()
                            } else {
                                maxOf(batch.text.length.toLong() * BYTES_PER_CHAR_ESTIMATE, readOffset.toLong())
                            }
                            val seg = segmentAtByte(batch, readOffset.toLong(), totalEst)
                            cursor = seg.itemIndex
                            if (seg.block != lastBlock) {
                                lastBlock = seg.block
                                main.post {
                                    if (sessionSeq.get() == mySeq) {
                                        _state.update { it.copy(index = lastBlock) }
                                        syncMedia()
                                    }
                                }
                            }
                        }
                    }

                    // Natural breath between ultra-long article batches
                    if (bIdx < batchSnapshot.lastIndex && sessionSeq.get() == mySeq) {
                        val silenceBytes = ByteArray(((trackSampleRate * 360L / 1000L) * 2L).toInt().coerceAtLeast(0))
                        if (silenceBytes.isNotEmpty()) {
                            waitWhilePaused(mySeq)
                            if (sessionSeq.get() == mySeq) {
                                trackRef?.write(silenceBytes, 0, silenceBytes.size, AudioTrack.WRITE_BLOCKING)
                            }
                        }
                    }
                    bIdx++
                }

                if (sessionSeq.get() == mySeq) {
                    main.post {
                        if (sessionSeq.get() == mySeq) finish()
                    }
                }
            } catch (e: Exception) {
                if (sessionSeq.get() != mySeq) return@execute
                val isExhausted = e is GeminiTts.AllModelsExhaustedException
                val msg = e.message ?: "Gemini speech unavailable."
                main.post {
                    if (sessionSeq.get() != mySeq) return@post
                    cancelGeminiStream()
                    _state.update {
                        it.copy(
                            status = NarrationStatus.Idle,
                            usingGemini = true,
                            buffering = false,
                            exhausted = isExhausted,
                            notice = msg,
                        )
                    }
                    dismissMedia()
                }
            } finally {
                if (sessionSeq.get() == mySeq) {
                    releaseTrack(trackRef)
                    activeTrack = null
                    activeConn = null
                    activeBuffer = null
                    activeBatchIdx = -1
                }
            }
        }
    }

    private fun getOrLoadCachedBuffer(
        cacheKey: String,
        url: String,
        voiceName: String,
        batchIndex: Int,
        batch: Batch,
    ): LiveBatchBuffer? {
        cacheGet(cacheKey)?.let { ram ->
            return LiveBatchBuffer(
                batch = batch,
                cacheKey = cacheKey,
                url = url,
                voiceName = voiceName,
                sampleRate = ram.sampleRate,
                model = ram.model,
                initialPcm = ram.pcm,
                alreadyDone = true,
            )
        }
        val disk = diskCache.get(url, voiceName, batchIndex) ?: return null
        cachePut(cacheKey, CachedBatch(disk.pcm, disk.sampleRate, disk.model))
        return LiveBatchBuffer(
            batch = batch,
            cacheKey = cacheKey,
            url = url,
            voiceName = voiceName,
            sampleRate = disk.sampleRate,
            model = disk.model,
            initialPcm = disk.pcm,
            alreadyDone = true,
        )
    }

    /**
     * Downloads an entire batch using the strict model chain:
     *   1. `gemini-3.8-flash-tts`
     *   2. `gemini-3.8-flash-lite-tts` (only if primary hits 429 before audio starts)
     * If both hit 429, fails with [GeminiTts.AllModelsExhaustedException].
     */
    private fun startSingleBatchFetch(mySeq: Int, apiKey: String, buffer: LiveBatchBuffer) {
        val myFetch = fetchSeq.incrementAndGet()
        fetchExecutor.execute {
            try {
                try {
                    Thread.sleep(REQUEST_DEBOUNCE_MS)
                } catch (_: InterruptedException) {
                    return@execute
                }
                if (sessionSeq.get() != mySeq || fetchSeq.get() != myFetch || buffer.isCancelled()) return@execute

                var lastQuota: GeminiTts.QuotaExhaustedException? = null
                var succeeded = false

                for ((modelIdx, model) in GeminiTts.MODEL_CHAIN.withIndex()) {
                    if (sessionSeq.get() != mySeq || fetchSeq.get() != myFetch || buffer.isCancelled()) return@execute
                    var receivedAny = false
                    var latestRate = GeminiTts.DEFAULT_SAMPLE_RATE
                    val shortLabel = GeminiTts.modelShortLabel(model)

                    main.post {
                        if (sessionSeq.get() == mySeq) {
                            activeModelName = model
                            _state.update {
                                it.copy(
                                    engineLabel = "$shortLabel · ${buffer.voiceName}",
                                    notice = if (modelIdx > 0) {
                                        "Flash TTS reached its limit · Switched to Flash Lite TTS"
                                    } else {
                                        it.notice
                                    },
                                )
                            }
                            syncMedia()
                        }
                    }

                    try {
                        GeminiTts.streamSpeech(
                            apiKey = apiKey,
                            text = buffer.batch.text,
                            voiceName = buffer.voiceName,
                            model = model,
                            isCancelled = {
                                sessionSeq.get() != mySeq || fetchSeq.get() != myFetch || buffer.isCancelled()
                            },
                            onConnectionReady = { conn -> activeConn = conn },
                        ) { pcm, sampleRate ->
                            if (sessionSeq.get() != mySeq || fetchSeq.get() != myFetch || buffer.isCancelled()) return@streamSpeech
                            receivedAny = true
                            latestRate = sampleRate
                            buffer.append(pcm, sampleRate, model)
                        }
                        activeConn = null
                        if (sessionSeq.get() != mySeq || fetchSeq.get() != myFetch || buffer.isCancelled()) return@execute
                        buffer.markDone(model)
                        val complete = buffer.snapshotBytes()
                        if (complete.isNotEmpty()) {
                            cachePut(buffer.cacheKey, CachedBatch(complete, latestRate, model))
                            diskCache.put(
                                url = buffer.url,
                                voiceName = buffer.voiceName,
                                batchIndex = buffer.batch.index,
                                model = model,
                                sampleRate = latestRate,
                                pcm = complete,
                            )
                            main.post {
                                if (sessionSeq.get() == mySeq) {
                                    _state.update { it.copy(cached = true) }
                                }
                            }
                        }
                        succeeded = true
                        break
                    } catch (q: GeminiTts.QuotaExhaustedException) {
                        activeConn = null
                        lastQuota = q
                        if (receivedAny) {
                            // Mid-stream error; don't splice a different voice mid-article
                            buffer.markFailed(q)
                            return@execute
                        }
                        // Try next model in chain (Flash TTS -> Flash Lite TTS)
                    }
                }

                if (!succeeded && !buffer.isCancelled()) {
                    val daily = lastQuota?.isDaily == true
                    val msg = if (daily) {
                        "All Gemini speech models have reached today\u2019s limit. Try again tomorrow or switch to On-device in Settings."
                    } else {
                        "All Gemini speech models are rate-limited right now. Wait a moment or switch to On-device in Settings."
                    }
                    buffer.markFailed(GeminiTts.AllModelsExhaustedException(daily, msg))
                }
            } catch (e: Exception) {
                activeConn = null
                if (!buffer.isCancelled()) buffer.markFailed(e)
            }
        }
    }

    private fun segmentAtByte(batch: Batch, bytePos: Long, totalBytes: Long): BatchSegment {
        val len = batch.text.length
        if (len <= 0 || totalBytes <= 0L) return batch.segments.first()
        val charPos = ((bytePos.toFloat() / totalBytes.toFloat()) * len).toInt().coerceIn(0, len)
        return batch.segments.lastOrNull { charPos >= it.startChar } ?: batch.segments.first()
    }

    private fun waitWhilePaused(mySeq: Int) {
        while (pausedForGemini && sessionSeq.get() == mySeq) {
            try {
                Thread.sleep(60L)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private fun createTrack(sampleRate: Int): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)
        return AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(minBuf * 2)
            .build()
    }

    private fun applyRateToTrack(track: AudioTrack?, rate: Float) {
        if (track == null) return
        runCatching {
            val params = PlaybackParams().setSpeed(rate.coerceIn(0.7f, 2.0f)).setPitch(1.0f)
            track.playbackParams = params
        }
    }

    private fun releaseTrack(track: AudioTrack?) {
        if (track == null) return
        runCatching {
            track.pause()
            track.flush()
            track.release()
        }
    }

    private fun cancelGeminiStream() {
        sessionSeq.incrementAndGet()
        fetchSeq.incrementAndGet()
        pausedForGemini = false
        pendingSeekOffset.set(-1)
        activeBuffer?.cancel()
        activeBuffer = null
        activeBatchIdx = -1
        val conn = activeConn
        activeConn = null
        if (conn != null) {
            Thread { runCatching { conn.disconnect() } }.start()
        }
        val t = activeTrack
        activeTrack = null
        releaseTrack(t)
    }

    private fun speakLocalFrom(start: Int) {
        val t = tts ?: return
        if (items.isEmpty()) return
        t.stop()
        t.setSpeechRate(_state.value.rate)
        _state.update {
            it.copy(
                usingGemini = false,
                engine = ENGINE_LOCAL,
                buffering = false,
                exhausted = false,
                engineLabel = "On-device voice",
                voiceLabel = currentLocalVoice?.let(::localLabel) ?: "Default voice",
                voiceTrait = "Device TTS",
            )
        }
        for (i in start until items.size) {
            t.speak(items[i].text, TextToSpeech.QUEUE_ADD, null, "u$i")
            t.playSilentUtterance(items[i].pauseMs, TextToSpeech.QUEUE_ADD, "s$i")
        }
        t.playSilentUtterance(1L, TextToSpeech.QUEUE_ADD, "end")
    }

    private fun finish() {
        cancelGeminiStream()
        abandonFocus()
        cursor = 0
        _state.update { it.copy(status = NarrationStatus.Idle, index = -1, buffering = false) }
        dismissMedia()
    }

    private fun syncMedia() {
        val update = {
            if (_state.value.status == NarrationStatus.Idle) {
                mediaControls.dismiss()
            } else {
                mediaControls.update(currentDetail, _state.value)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) update() else main.post(update)
    }

    private fun dismissMedia() {
        if (Looper.myLooper() == Looper.getMainLooper()) mediaControls.dismiss()
        else main.post { mediaControls.dismiss() }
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

private inline fun kotlinx.coroutines.flow.MutableStateFlow<NarrationState>.update(
    transform: (NarrationState) -> NarrationState,
) {
    while (true) {
        val prev = value
        val next = transform(prev)
        if (compareAndSet(prev, next)) return
    }
}
