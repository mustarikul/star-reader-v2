package app.starreader.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * @param timestamp when page 0 was last fetched from the site (not when older pages were added)
 * @param pages how many listing pages the saved list covers (1 = only the newest page)
 */
data class Cached(val timestamp: Long, val articles: List<Article>, val pages: Int = 1)

/** JSON file cache of each chip's listing, so every chip opens instantly and works offline. */
object NewsCache {
    private const val MAX_ITEMS = 400

    private fun file(context: Context, key: String) = File(context.filesDir, "cache_$key.json")

    @Synchronized
    fun save(
        context: Context,
        key: String,
        list: List<Article>,
        pages: Int = 1,
        timestamp: Long = System.currentTimeMillis(),
    ) {
        val arr = JSONArray()
        list.take(MAX_ITEMS).forEach {
            arr.put(
                JSONObject()
                    .put("u", it.url)
                    .put("t", it.title)
                    .put("i", it.imageUrl ?: JSONObject.NULL)
                    .put("c", it.category)
                    .put("s", it.source)
                    .put("p", it.publishedAt),
            )
        }
        val root = JSONObject().put("ts", timestamp).put("pages", pages).put("items", arr)
        runCatching { file(context, key).writeText(root.toString()) }
    }

    @Synchronized
    fun load(context: Context, key: String): Cached? = runCatching {
        val f = file(context, key)
        check(f.exists())
        val root = JSONObject(f.readText())
        val arr = root.getJSONArray("items")
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Article(
                url = o.getString("u"),
                title = o.getString("t"),
                imageUrl = if (o.isNull("i")) null else o.getString("i"),
                category = o.getString("c"),
                source = o.optString("s", "ds"),
                publishedAt = o.optLong("p", 0L),
            )
        }
        Cached(root.getLong("ts"), list, root.optInt("pages", 1))
    }.getOrNull()
}
