package app.starreader.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.glance.appwidget.updateAll
import app.starreader.MainActivity
import app.starreader.data.Article
import app.starreader.data.Cached
import app.starreader.data.Feed
import app.starreader.data.NewsCache
import app.starreader.data.Sources
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** Widgets show the merged feed of both sites. */
object WidgetRefresher {
    private const val FRESH_MS = 30 * 60_000L
    private val KEY get() = Sources.ALL.key

    suspend fun updateWidgets(context: Context) {
        HeadlinesWidget().updateAll(context)
        TopStoryWidget().updateAll(context)
    }

    /** Fetch the latest stories, cache them, and redraw every widget. */
    suspend fun refresh(context: Context): Boolean = try {
        val list = Feed.page(Sources.ALL, 0)
        if (list.isNotEmpty()) NewsCache.save(context, KEY, list)
        updateWidgets(context)
        list.isNotEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** Used when a widget draws: cached data if recent, otherwise a quick network try. */
    suspend fun cachedOrFetch(context: Context): Cached? {
        val cached = NewsCache.load(context, KEY)
        val fresh = cached != null && System.currentTimeMillis() - cached.timestamp < FRESH_MS
        if (fresh) return cached
        val loaded = try {
            withTimeoutOrNull(12_000) {
                val list = Feed.page(Sources.ALL, 0)
                if (list.isNotEmpty()) NewsCache.save(context, KEY, list)
                NewsCache.load(context, KEY)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        return loaded ?: cached
    }
}

/** "TBS · BANKING" style label shown above a headline. */
fun articleLabel(a: Article): String {
    val short = Sources.byId(a.source)?.shortName
    return if (short != null) "$short \u00B7 ${a.category}" else a.category
}

/** Tapping a headline opens it straight in the in-app reader. */
fun articleIntent(context: Context, url: String?): Intent =
    Intent(context, MainActivity::class.java).apply {
        action = Intent.ACTION_VIEW
        if (url != null) data = Uri.parse(url)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
