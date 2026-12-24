package app.starreader.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.IOException

/** One entry point for listing pages. */
object Feed {
    suspend fun page(section: Section, page: Int): List<Article> {
        if (section.source == Sources.ALL.source) return frontPages()
        val source = Sources.byId(section.source) ?: throw IOException("Unknown source")
        return source.loadSection(section, page)
    }

    /**
     * Used only by the home-screen widgets: both papers' front pages, one story from each in turn.
     * A paper that fails does not stop the other one.
     */
    private suspend fun frontPages(): List<Article> = coroutineScope {
        val results = Sources.all.map { s ->
            async {
                try {
                    Result.success(s.loadSection(s.home, 0))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure<List<Article>>(e)
                }
            }
        }.awaitAll()
        val lists = results.mapNotNull { it.getOrNull() }
        if (lists.isEmpty()) {
            throw results.firstNotNullOfOrNull { it.exceptionOrNull() } ?: IOException("No sources")
        }
        val out = ArrayList<Article>()
        var i = 0
        while (lists.any { i < it.size }) {
            for (l in lists) if (i < l.size) out += l[i]
            i++
        }
        out
    }
}
