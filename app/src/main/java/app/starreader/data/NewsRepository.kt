package app.starreader.data

import android.content.Context
import app.starreader.widget.WidgetRefresher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException

class NewsRepository(private val context: Context) {
    private val articles = ArticleCache(context)

    init {
        CloudflareWebFetcher.init(context)
    }

    fun cached(section: Section): Cached? = NewsCache.load(context, section.key)

    /** Fetches the newest page of a section and saves it. Only called when the user asks. */
    suspend fun refresh(section: Section): List<Article> {
        val list = Feed.page(section, 0)
        if (list.isNotEmpty()) {
            NewsCache.save(context, section.key, list, pages = 1)
            if (section == Sources.ALL) WidgetRefresher.updateWidgets(context)
        }
        return list
    }

    /** Older stories: page 1, 2, 3... */
    suspend fun more(section: Section, page: Int): List<Article> = Feed.page(section, page)

    /** Remembers how far down a chip has been loaded, so it reopens exactly there offline. */
    fun saveProgress(section: Section, list: List<Article>, pages: Int, timestamp: Long) {
        NewsCache.save(context, section.key, list, pages, timestamp)
    }

    /** Cached copy first (instant, works offline); otherwise fetched and then cached. */
    suspend fun article(url: String): ArticleDetail {
        withContext(Dispatchers.IO) { articles.load(url) }?.let { return it }
        val source = Sources.sourceOfUrl(url) ?: throw IOException("This link isn't supported.")
        val detail = source.loadArticle(url)
        withContext(Dispatchers.IO) { articles.save(url, detail) }
        return detail
    }

    fun cachedSummary(url: String): String? = articles.loadSummary(url)

    fun saveSummary(url: String, text: String) = articles.saveSummary(url, text)

    /**
     * Quietly saves the first few stories of a freshly loaded chip so they can be read offline.
     * Gentle on the sites (one at a time, short pauses) and stops after two consecutive failures.
     */
    suspend fun prefetch(list: List<Article>, count: Int = PREFETCH_COUNT) {
        var failures = 0
        for (a in list.take(count)) {
            if (articles.has(a.url)) continue
            delay(400)
            try {
                val source = Sources.byId(a.source) ?: continue
                articles.save(a.url, source.loadArticle(a.url))
                failures = 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (++failures >= 2) return
            }
        }
    }

    companion object {
        /** Set to 0 to turn off offline pre-fetching of article text. */
        const val PREFETCH_COUNT = 8
    }
}
