package app.starreader.data

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * Persistent 48-hour disk cache for narrated PCM audio so re-listening, seeking,
 * and reopening articles never re-spends Gemini TTS quota.
 *
 * Stored strictly under `context.cacheDir/tts_cache/` with automatic TTL & size pruning.
 */
class TtsCache(context: Context) {
    companion object {
        const val TTL_MS: Long = 48L * 60L * 60L * 1000L // 48 hours
        const val MAX_CACHE_BYTES: Long = 100L * 1024L * 1024L // 100 MB
        private const val MAGIC = 0x53525031 // "SRP1"
    }

    data class Entry(
        val pcm: ByteArray,
        val sampleRate: Int,
        val model: String,
        val createdAtMs: Long,
    )

    private val dir = File(context.applicationContext.cacheDir, "tts_cache").apply { mkdirs() }
    private val lock = Any()

    private fun fileFor(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hex = buildString(digest.size * 2) {
            for (b in digest) append("%02x".format(b))
        }
        return File(dir, "$hex.srpcm")
    }

    fun get(url: String, voiceName: String, batchIndex: Int): Entry? = synchronized(lock) {
        val key = "$url|$voiceName|b$batchIndex"
        val file = fileFor(key)
        if (!file.exists()) return@synchronized null
        return@synchronized try {
            val bytes = file.readBytes()
            DataInputStream(ByteArrayInputStream(bytes)).use { inp ->
                val magic = inp.readInt()
                if (magic != MAGIC) {
                    file.delete()
                    return@synchronized null
                }
                val createdAt = inp.readLong()
                if (System.currentTimeMillis() - createdAt > TTL_MS) {
                    file.delete()
                    return@synchronized null
                }
                val sampleRate = inp.readInt().coerceIn(8_000, 96_000)
                val model = inp.readUTF()
                val pcmLen = inp.readInt()
                if (pcmLen <= 0 || pcmLen > 64 * 1024 * 1024) {
                    file.delete()
                    return@synchronized null
                }
                val pcm = ByteArray(pcmLen)
                inp.readFully(pcm)
                file.setLastModified(System.currentTimeMillis())
                Entry(pcm = pcm, sampleRate = sampleRate, model = model, createdAtMs = createdAt)
            }
        } catch (_: Exception) {
            file.delete()
            null
        }
    }

    fun put(url: String, voiceName: String, batchIndex: Int, model: String, sampleRate: Int, pcm: ByteArray) {
        if (pcm.isEmpty() || pcm.size.toLong() > MAX_CACHE_BYTES / 2L) return
        synchronized(lock) {
            try {
                val key = "$url|$voiceName|b$batchIndex"
                val file = fileFor(key)
                val tmp = File(dir, "${file.name}.tmp")
                val outBytes = ByteArrayOutputStream(pcm.size + 64)
                DataOutputStream(outBytes).use { out ->
                    out.writeInt(MAGIC)
                    out.writeLong(System.currentTimeMillis())
                    out.writeInt(sampleRate)
                    out.writeUTF(model)
                    out.writeInt(pcm.size)
                    out.write(pcm)
                }
                tmp.writeBytes(outBytes.toByteArray())
                if (!tmp.renameTo(file)) {
                    file.writeBytes(outBytes.toByteArray())
                    tmp.delete()
                }
                pruneLocked()
            } catch (_: Exception) {
                // Ignore disk full or I/O errors; playback still works from memory.
            }
        }
    }

    fun totalSizeBytes(): Long = synchronized(lock) {
        pruneLocked()
        dir.listFiles()?.filter { it.isFile && it.extension == "srpcm" }?.sumOf { it.length() } ?: 0L
    }

    fun clear(): Int = synchronized(lock) {
        var count = 0
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.delete()) count++
        }
        count
    }

    fun prune() = synchronized(lock) {
        pruneLocked()
    }

    private fun pruneLocked() {
        val now = System.currentTimeMillis()
        val files = dir.listFiles()?.filter { it.isFile }?.toMutableList() ?: return
        val iter = files.iterator()
        while (iter.hasNext()) {
            val f = iter.next()
            if (f.extension == "tmp" && now - f.lastModified() > 5 * 60_000L) {
                f.delete()
                iter.remove()
                continue
            }
            if (f.extension == "srpcm" && now - f.lastModified() > TTL_MS) {
                f.delete()
                iter.remove()
            }
        }
        val active = files.filter { it.extension == "srpcm" }.sortedBy { it.lastModified() }
        var total = active.sumOf { it.length() }
        for (f in active) {
            if (total <= MAX_CACHE_BYTES) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }
}
