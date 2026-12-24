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
    val engineLabel: String = "On-device voice",
    val buffering: Boolean = false,
    val notice: String? = null,
    val usingGemini: Boolean = false,
    /** No text-to-speech engine or English voice on this phone and no Gemini key. */
    val unavailable: Boolean = false,
)

/**
 * News narrator:
 * - When a Gemini API key is configured, streams strictly from `gemini-3.8-flash-lite-tts`
 *   using batched multi-paragraph requests and in-memory PCM caching to avoid rate limits.
 *   Does not fall back to another model or to on-device speech when Gemini is configured.
 * - When no Gemini API key is configured, uses on-device Android TextToSpeech.
 */
class Narrator(context: Context, private val prefs: SharedPreferences) {
    private companion object {
        const val MAX_BATCH_CHARS = 2_000
        const val MAX_CACHE_BYTES = 18 * 1024 * 1024
        const val BYTES_PER_CHAR_ESTIMATE = 3_200L
        const val REQUEST_DEBOUNCE_MS = 160L
    }

    private data class Item(val text: String, val block: Int, val pauseMs: Long)
    private data class BatchSegment(val itemIndex: Int, val block: Int, val startChar: Int, val endChar: Int)
    private data class Batch(val index: Int, val text: String, val segments: List<BatchSegment>)
    private data class CachedBatch(val pcm: ByteArray, val sampleRate: Int)

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(AudioManager::class.java)
    private val streamExecutor = Executors.newSingleThreadExecutor()
    private val sessionSeq = AtomicInteger(0)

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val _state = MutableStateFlowInit(prefs.getFloat("tts_rate", 1f))
    val state: kotlinx.coroutines.flow.StateFlow<NarrationState> = _state

    private var tts: TextToSpeech? = null
    private var localVoices: List<Voice> = emptyList()
    private var currentLocalVoice: Voice? = null
    private var localReady = false

    private var geminiVoice = GeminiTts.findVoice(prefs.getString("gemini_tts_voice", GeminiTts.DEFAULT_VOICE))
    private var activeTrack: AudioTrack? = null
    private var activeConn: HttpURLConnection? = null
    private var trackSampleRate = GeminiTts.DEFAULT_SAMPLE_RATE
    @Volatile private var pausedForGemini = false

    private var items: List<Item> = emptyList()
    private var batches: List<Batch> = emptyList()
    private val cacheLock = Any()
    private var cachedBytes = 0
    private val pcmCache = LinkedHashMap<String, CachedBatch>(24, 0.75f, true)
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

    /** Item to (re)start from; moves as speech progresses. */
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
        tts = TextToSpeech(app) { status ->
            main.post {
                val t = tts
                if (status != TextToSpeech.SUCCESS || t == null) {
                    localReady = false
                    if (!hasGeminiKey()) _state.update { it.copy(unavailable = true) }
                } else {
                    onLocalReady(t)
                }
            }
        }
    }

    private fun hasGeminiKey(): Boolean = prefs.getString("gemini_key", "").orEmpty().trim().isNotBlank()

    private fun refreshEngineBadge() {
        if (hasGeminiKey()) {
            _state.update {
                it.copy(
                    ready = true,
                    unavailable = false,
                    usingGemini = true,
                    engineLabel = "Gemini · ${geminiVoice.name}",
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
                    usingGemini = false,
                    engineLabel = "On-device voice",
                    voiceLabel = lv?.let(::localLabel) ?: "Voice",
                    voiceTrait = "Device TTS",
                )
            }
        }
    }

    /** Called when the user saves or removes the Gemini API key. */
    fun onApiKeyChanged() {
        main.post { refreshEngineBadge() }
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
                if (!hasGeminiKey()) _state.update { it.copy(unavailable = true) }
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
        if (!hasGeminiKey()) {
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
        if (value.pcm.isEmpty() || value.pcm.size > MAX_CACHE_BYTES) return
        synchronized(cacheLock) {
            val prev = pcmCache.put(key, value)
            if (prev != null) cachedBytes -= prev.pcm.size
            cachedBytes += value.pcm.size
            val iter = pcmCache.entries.iterator()
            while (cachedBytes > MAX_CACHE_BYTES && iter.hasNext()) {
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
        if (!_state.value.ready && !hasGeminiKey()) return
        requestFocus()

        if (pausedForGemini && activeTrack != null && _state.value.usingGemini) {
            pausedForGemini = false
            runCatching {
                applyRateToTrack(activeTrack, _state.value.rate)
                activeTrack?.play()
            }
            _state.update { it.copy(status = NarrationStatus.Playing, buffering = false) }
            syncMedia()
            return
        }

        _state.update { it.copy(status = NarrationStatus.Playing, notice = null) }
        syncMedia()
        startFrom(cursor.coerceIn(0, items.size - 1))
    }

    fun pause() {
        if (_state.value.status != NarrationStatus.Playing) return
        if (_state.value.usingGemini && activeTrack != null) {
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
        pausedForGemini = false
        _state.update { it.copy(index = items[target].block) }
        syncMedia()
        if (_state.value.status == NarrationStatus.Playing) startFrom(target)
        else {
            cancelGeminiStream()
        }
    }

    fun stop() {
        cancelGeminiStream()
        pausedForGemini = false
        tts?.stop()
        abandonFocus()
        cursor = 0
        _state.update { it.copy(status = NarrationStatus.Idle, index = -1, buffering = false, notice = null) }
        dismissMedia()
    }

    fun cycleRate() {
        val steps = listOf(0.85f, 1.0f, 1.15f, 1.3f, 1.5f)
        val cur = _state.value.rate
        val i = steps.indexOfFirst { it > cur + 0.001f }
        val next = if (i < 0) steps.first() else steps[i]
        prefs.edit().putFloat("tts_rate", next).apply()
        _state.update { it.copy(rate = next) }
        if (hasGeminiKey()) {
            activeTrack?.let { applyRateToTrack(it, next) }
        } else if (_state.value.status == NarrationStatus.Playing) {
            speakLocalFrom(cursor)
        }
    }

    fun cycleVoice() {
        val idx = GeminiTts.VOICES.indexOfFirst { it.name == geminiVoice.name }
        if (hasGeminiKey()) {
            geminiVoice = GeminiTts.VOICES[(idx + 1) % GeminiTts.VOICES.size]
            prefs.edit().putString("gemini_tts_voice", geminiVoice.name).apply()
            pausedForGemini = false
            _state.update {
                it.copy(
                    usingGemini = true,
                    engineLabel = "Gemini · ${geminiVoice.name}",
                    voiceLabel = geminiVoice.name,
                    voiceTrait = geminiVoice.trait,
                )
            }
            if (_state.value.status == NarrationStatus.Playing) startFrom(cursor)
            else if (_state.value.status == NarrationStatus.Paused) syncMedia()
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
        streamExecutor.shutdownNow()
        tts?.stop()
        tts?.shutdown()
        tts = null
        abandonFocus()
    }

    // ---------- Routing ----------

    private fun startFrom(start: Int) {
        if (hasGeminiKey()) {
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
            speakLocalFrom(start)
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

        _state.update {
            it.copy(
                usingGemini = true,
                engineLabel = "Gemini · $voiceName",
                voiceLabel = voiceName,
                voiceTrait = geminiVoice.trait,
                buffering = true,
                notice = null,
            )
        }

        streamExecutor.execute {
            var trackRef: AudioTrack? = null
            try {
                for (bIdx in startBatchIdx until batchSnapshot.size) {
                    if (sessionSeq.get() != mySeq) return@execute
                    val fullBatch = batchSnapshot[bIdx]
                    val targetItemIdx = if (bIdx == startBatchIdx) start else fullBatch.segments.first().itemIndex
                    val firstSeg = fullBatch.segments.firstOrNull { it.itemIndex >= targetItemIdx }
                        ?: fullBatch.segments.first()
                    val fullCacheKey = "$urlKey|$voiceName|b$bIdx"
                    val cachedFull = cacheGet(fullCacheKey)

                    if (cachedFull != null) {
                        val playStartChar = firstSeg.startChar
                        val ratio = if (fullBatch.text.isNotEmpty()) {
                            playStartChar.toFloat() / fullBatch.text.length.toFloat()
                        } else 0f
                        val startByte = ((ratio * cachedFull.pcm.size).toInt() and 1.inv())
                            .coerceIn(0, cachedFull.pcm.size)
                        val sampleRate = cachedFull.sampleRate

                        if (trackRef == null || sampleRate != trackSampleRate) {
                            releaseTrack(trackRef)
                            trackSampleRate = sampleRate
                            trackRef = createTrack(sampleRate)
                            activeTrack = trackRef
                            applyRateToTrack(trackRef, _state.value.rate)
                            trackRef?.play()
                        }
                        cursor = firstSeg.itemIndex
                        var lastBlock = firstSeg.block
                        main.post {
                            if (sessionSeq.get() == mySeq) {
                                _state.update { it.copy(index = lastBlock, buffering = false) }
                            }
                        }

                        var offset = startByte
                        val step = 8192
                        while (offset < cachedFull.pcm.size && sessionSeq.get() == mySeq) {
                            waitWhilePaused(mySeq)
                            if (sessionSeq.get() != mySeq) return@execute
                            val len = minOf(step, cachedFull.pcm.size - offset)
                            val t = trackRef ?: break
                            val written = t.write(cachedFull.pcm, offset, len, AudioTrack.WRITE_BLOCKING)
                            if (written <= 0) break
                            offset += written

                            val seg = segmentAtByte(fullBatch, offset.toLong(), cachedFull.pcm.size.toLong())
                            cursor = seg.itemIndex
                            if (seg.block != lastBlock) {
                                lastBlock = seg.block
                                main.post {
                                    if (sessionSeq.get() == mySeq) {
                                        _state.update { it.copy(index = lastBlock) }
                                    }
                                }
                            }
                        }
                    } else {
                        val subSegs = if (firstSeg.itemIndex == fullBatch.segments.first().itemIndex) {
                            fullBatch.segments
                        } else {
                            val shift = firstSeg.startChar
                            fullBatch.segments
                                .filter { it.itemIndex >= firstSeg.itemIndex }
                                .map { it.copy(startChar = (it.startChar - shift).coerceAtLeast(0), endChar = (it.endChar - shift).coerceAtLeast(0)) }
                        }
                        val subText = if (firstSeg.itemIndex == fullBatch.segments.first().itemIndex) {
                            fullBatch.text
                        } else {
                            fullBatch.text.substring(firstSeg.startChar.coerceIn(0, fullBatch.text.length))
                        }
                        val subBatch = Batch(bIdx, subText, subSegs)
                        val cacheKey = if (firstSeg.itemIndex == fullBatch.segments.first().itemIndex) {
                            fullCacheKey
                        } else {
                            "$urlKey|$voiceName|b$bIdx:i${firstSeg.itemIndex}"
                        }
                        val cachedSub = if (cacheKey != fullCacheKey) cacheGet(cacheKey) else null

                        if (cachedSub != null) {
                            val sampleRate = cachedSub.sampleRate
                            if (trackRef == null || sampleRate != trackSampleRate) {
                                releaseTrack(trackRef)
                                trackSampleRate = sampleRate
                                trackRef = createTrack(sampleRate)
                                activeTrack = trackRef
                                applyRateToTrack(trackRef, _state.value.rate)
                                trackRef?.play()
                            }
                            cursor = subSegs.first().itemIndex
                            var lastBlock = subSegs.first().block
                            main.post {
                                if (sessionSeq.get() == mySeq) {
                                    _state.update { it.copy(index = lastBlock, buffering = false) }
                                }
                            }
                            var offset = 0
                            val step = 8192
                            while (offset < cachedSub.pcm.size && sessionSeq.get() == mySeq) {
                                waitWhilePaused(mySeq)
                                if (sessionSeq.get() != mySeq) return@execute
                                val len = minOf(step, cachedSub.pcm.size - offset)
                                val t = trackRef ?: break
                                val written = t.write(cachedSub.pcm, offset, len, AudioTrack.WRITE_BLOCKING)
                                if (written <= 0) break
                                offset += written
                                val seg = segmentAtByte(subBatch, offset.toLong(), cachedSub.pcm.size.toLong())
                                cursor = seg.itemIndex
                                if (seg.block != lastBlock) {
                                    lastBlock = seg.block
                                    main.post {
                                        if (sessionSeq.get() == mySeq) {
                                            _state.update { it.copy(index = lastBlock) }
                                        }
                                    }
                                }
                            }
                        } else {
                            cursor = subSegs.first().itemIndex
                            var lastBlock = subSegs.first().block
                            main.post {
                                if (sessionSeq.get() == mySeq) {
                                    _state.update { it.copy(index = lastBlock, buffering = true) }
                                }
                            }

                            // Brief debounce on rapid skip presses before making an API request
                            try {
                                Thread.sleep(REQUEST_DEBOUNCE_MS)
                            } catch (_: InterruptedException) {
                                return@execute
                            }
                            if (sessionSeq.get() != mySeq) return@execute

                            var firstChunk = true
                            var bytesWritten = 0L
                            var streamRate = trackSampleRate
                            val estTotalBytes = (subBatch.text.length.toLong() * BYTES_PER_CHAR_ESTIMATE).coerceAtLeast(16_384L)
                            val recorder = ByteArrayOutputStream()
                            var canCache = true

                            GeminiTts.streamSpeech(
                                apiKey = key,
                                text = subBatch.text,
                                voiceName = voiceName,
                                isCancelled = { sessionSeq.get() != mySeq },
                                onConnectionReady = { conn -> activeConn = conn },
                            ) { pcm, sampleRate ->
                                if (sessionSeq.get() != mySeq) return@streamSpeech
                                streamRate = sampleRate
                                if (canCache) {
                                    if (recorder.size() + pcm.size <= MAX_CACHE_BYTES) {
                                        recorder.write(pcm)
                                    } else {
                                        canCache = false
                                    }
                                }
                                if (trackRef == null || sampleRate != trackSampleRate) {
                                    releaseTrack(trackRef)
                                    trackSampleRate = sampleRate
                                    trackRef = createTrack(sampleRate)
                                    activeTrack = trackRef
                                    applyRateToTrack(trackRef, _state.value.rate)
                                    trackRef?.play()
                                }
                                if (firstChunk) {
                                    firstChunk = false
                                    main.post {
                                        if (sessionSeq.get() == mySeq) {
                                            _state.update { it.copy(buffering = false) }
                                            syncMedia()
                                        }
                                    }
                                }
                                var offset = 0
                                while (offset < pcm.size && sessionSeq.get() == mySeq) {
                                    waitWhilePaused(mySeq)
                                    if (sessionSeq.get() != mySeq) return@streamSpeech
                                    val t = trackRef ?: break
                                    val written = t.write(pcm, offset, pcm.size - offset, AudioTrack.WRITE_BLOCKING)
                                    if (written <= 0) break
                                    offset += written
                                    bytesWritten += written
                                    val denom = maxOf(estTotalBytes, bytesWritten)
                                    val seg = segmentAtByte(subBatch, bytesWritten, denom)
                                    cursor = seg.itemIndex
                                    if (seg.block != lastBlock) {
                                        lastBlock = seg.block
                                        main.post {
                                            if (sessionSeq.get() == mySeq) {
                                                _state.update { it.copy(index = lastBlock) }
                                            }
                                        }
                                    }
                                }
                            }
                            activeConn = null
                            if (sessionSeq.get() != mySeq) return@execute
                            if (canCache && recorder.size() > 0) {
                                cachePut(cacheKey, CachedBatch(recorder.toByteArray(), streamRate))
                            }
                        }
                    }

                    // Natural breath between batched sections
                    if (bIdx < batchSnapshot.lastIndex) {
                        val silenceBytes = ByteArray(((trackSampleRate * 360L / 1000L) * 2L).toInt().coerceAtLeast(0))
                        if (silenceBytes.isNotEmpty()) {
                            waitWhilePaused(mySeq)
                            if (sessionSeq.get() == mySeq) {
                                trackRef?.write(silenceBytes, 0, silenceBytes.size, AudioTrack.WRITE_BLOCKING)
                            }
                        }
                    }
                }
                if (sessionSeq.get() == mySeq) {
                    main.post {
                        if (sessionSeq.get() == mySeq) finish()
                    }
                }
            } catch (e: Exception) {
                if (sessionSeq.get() != mySeq) return@execute
                val msg = e.message ?: "Gemini speech unavailable."
                main.post {
                    if (sessionSeq.get() != mySeq) return@post
                    cancelGeminiStream()
                    _state.update {
                        it.copy(
                            status = NarrationStatus.Idle,
                            usingGemini = true,
                            buffering = false,
                            engineLabel = "Gemini · $voiceName",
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
                }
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
        pausedForGemini = false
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
                buffering = false,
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

private fun MutableStateFlowInit(rate: Float) =
    kotlinx.coroutines.flow.MutableStateFlow(NarrationState(rate = rate))

private inline fun kotlinx.coroutines.flow.MutableStateFlow<NarrationState>.update(
    transform: (NarrationState) -> NarrationState,
) {
    while (true) {
        val prev = value
        val next = transform(prev)
        if (compareAndSet(prev, next)) return
    }
}
