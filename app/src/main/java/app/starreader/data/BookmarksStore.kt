package app.starreader.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Persists bookmarked stories locally so they stay available offline under the Saved tab. */
class BookmarksStore(context: Context) {
    private val prefs = context.getSharedPreferences("bookmarks", Context.MODE_PRIVATE)

    fun load(): List<Article> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        Article(
                            url = o.getString("url"),
                            title = o.getString("title"),
                            imageUrl = o.optString("imageUrl").takeIf { it.isNotBlank() },
                            category = o.optString("category"),
                            source = o.optString("source"),
                            publishedAt = o.optLong("publishedAt", 0L),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun toggle(article: Article): List<Article> {
        val current = load().toMutableList()
        val idx = current.indexOfFirst { it.url == article.url }
        if (idx >= 0) {
            current.removeAt(idx)
        } else {
            current.add(0, article)
        }
        save(current)
        return current
    }

    fun remove(url: String): List<Article> {
        val updated = load().filterNot { it.url == url }
        save(updated)
        return updated
    }

    fun clear(): List<Article> {
        prefs.edit().remove(KEY).apply()
        return emptyList()
    }

    private fun save(list: List<Article>) {
        val arr = JSONArray()
        for (a in list.take(200)) {
            arr.put(
                JSONObject()
                    .put("url", a.url)
                    .put("title", a.title)
                    .put("imageUrl", a.imageUrl ?: "")
                    .put("category", a.category)
                    .put("source", a.source)
                    .put("publishedAt", a.publishedAt),
            )
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private companion object {
        const val KEY = "saved_articles"
    }
}
