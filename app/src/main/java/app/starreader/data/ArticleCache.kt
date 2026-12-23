package app.starreader.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Opened (and pre-fetched) articles are kept on disk so they can be read offline. */
class ArticleCache(context: Context) {
    private val dir = File(context.filesDir, "articles").apply { mkdirs() }

    private fun hash(url: String): String =
        MessageDigest.getInstance("MD5").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun file(url: String) = File(dir, hash(url) + ".json")

    private fun summaryFile(url: String) = File(dir, hash(url) + ".sum")

    fun loadSummary(url: String): String? =
        runCatching { summaryFile(url).takeIf { it.exists() }?.readText() }.getOrNull()

    fun saveSummary(url: String, text: String) {
        runCatching { summaryFile(url).writeText(text) }
    }

    fun has(url: String): Boolean = file(url).exists()

    private fun JSONObject.str(name: String): String? =
        if (has(name) && !isNull(name)) getString(name).takeIf { it.isNotEmpty() } else null

    @Synchronized
    fun load(url: String): ArticleDetail? = runCatching {
        val f = file(url)
        check(f.exists())
        val o = JSONObject(f.readText())
        val arr = o.getJSONArray("b")
        ArticleDetail(
            url = o.getString("u"),
            title = o.getString("t"),
            imageUrl = o.str("i"),
            category = o.optString("c", ""),
            source = o.optString("s", ""),
            standfirst = o.str("f"),
            published = o.str("d"),
            author = o.str("a"),
            blocks = (0 until arr.length()).map { i ->
                val b = arr.getJSONObject(i)
                Block(b.getString("t"), b.optBoolean("h"), b.optBoolean("l"))
            },
        )
    }.getOrNull()

    @Synchronized
    fun save(url: String, d: ArticleDetail) {
        val blocks = JSONArray()
        d.blocks.forEach {
            blocks.put(JSONObject().put("t", it.text).put("h", it.heading).put("l", it.bullet))
        }
        val o = JSONObject()
            .put("u", d.url)
            .put("t", d.title)
            .put("i", d.imageUrl ?: JSONObject.NULL)
            .put("c", d.category)
            .put("s", d.source)
            .put("f", d.standfirst ?: JSONObject.NULL)
            .put("d", d.published ?: JSONObject.NULL)
            .put("a", d.author ?: JSONObject.NULL)
            .put("b", blocks)
        runCatching { file(url).writeText(o.toString()) }
        prune()
    }

    /** Keep the 250 most recently saved articles. */
    private fun prune() {
        val files = dir.listFiles() ?: return
        if (files.size <= MAX_FILES) return
        files.sortedBy { it.lastModified() }.take(files.size - MAX_FILES).forEach { it.delete() }
    }

    private companion object {
        const val MAX_FILES = 250
    }
}
