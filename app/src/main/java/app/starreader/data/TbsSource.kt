package app.starreader.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI

/**
 * The Business Standard (English). Same approach as the Daily Star: read the public pages.
 * Videos, podcasts, galleries, infographics, cartoons and the Bangla edition are left out.
 */
object TbsSource : NewsSource {
    private const val BASE = "https://www.tbsnews.net"
    private val ID_SUFFIX = Regex("-\\d{6,9}$")
    private val BLOCKED = setOf(
        "bangla", "videos", "video", "podcast", "gallery", "infograph", "cartoons",
        "govt-ad", "job", "jobs", "tags", "author", "search", "user", "subscribe",
        "tbs-subscribe", "epaper", "events-calendar",
    )

    override val id = "tbs"
    override val name = "The Business Standard"
    override val shortName = "TBS"
    override val latest = Section("Latest", "/latest", "tbs")
    override val home = latest

    override val categories: List<Category> = listOf(
        Category("Latest", latest),
        cat("tbs", "Top", "/"),
        cat(
            "tbs", "Economy", "/economy",
            "Banking" to "/economy/banking",
            "Stocks" to "/economy/stocks",
            "Industry" to "/economy/industry",
            "Bazaar" to "/economy/bazaar",
            "RMG" to "/economy/rmg",
            "Corporates" to "/economy/corporates",
            "Aviation" to "/economy/aviation",
            "Energy" to "/economy/energy",
            "Budget" to "/economy/budget",
            "NBR" to "/nbr",
        ),
        cat(
            "tbs", "Bangladesh", "/bangladesh",
            "Politics" to "/bangladesh/politics",
            "Crime" to "/bangladesh/crime",
            "Court" to "/bangladesh/court",
            "Education" to "/bangladesh/education",
            "Health" to "/bangladesh/health",
        ),
        cat(
            "tbs", "World", "/world",
            "South Asia" to "/world/south-asia",
            "USA" to "/worldbiz/usa",
            "China" to "/worldbiz/china",
        ),
        cat(
            "tbs", "Opinion", "/thoughts",
            "Analysis" to "/analysis",
            "Interviews" to "/interviews",
            "Long Read" to "/long-read",
            "Explainer" to "/explainer",
            rootLabel = "Thoughts",
        ),
        cat(
            "tbs", "Features", "/features",
            "Panorama" to "/features/panorama",
            "Big Picture" to "/features/big-picture",
            "Pursuit" to "/features/pursuit",
            "Habitat" to "/features/habitat",
            "Tales from the Edge" to "/features/tales-from-the-edge",
            "Splash" to "/splash",
            "Mode" to "/features/mode",
            "Tech" to "/tech",
            "Explorer" to "/features/explorer",
            "Brands" to "/features/brands",
            "In Focus" to "/features/focus",
            "Book Review" to "/features/book-review",
            "Earth" to "/environment/nature",
            "Food" to "/features/food",
            "Luxury" to "/features/luxury",
            "Wheels" to "/features/wheels",
        ),
        cat(
            "tbs", "Sports", "/sports",
            "Cricket" to "/sports/cricket",
            "Football" to "/sports/football",
        ),
        cat(
            "tbs", "More", "/offbeat",
            "Climate Change" to "/environment/climate-change",
            "Supplement" to "/supplement",
            "Magazine" to "/magazine",
            rootLabel = "Offbeat",
        ),
    )

    /**
     * Most TBS articles end in a numeric id (…-1638051) but some have none, so a long
     * headline-style last segment also counts. Section pages have short slugs.
     */
    override fun normalizeArticleUrl(raw: String): String? {
        if (raw.isBlank()) return null
        val clean = raw.substringBefore('#').substringBefore('?').trimEnd('/')
        val uri = try {
            URI(clean)
        } catch (e: Exception) {
            return null
        }
        val host = uri.host ?: return null
        if (host != "www.tbsnews.net" && host != "tbsnews.net") return null
        val path = uri.path ?: return null
        val segs = path.trim('/').split('/')
        if (segs.size < 2 || segs[0] in BLOCKED) return null
        val looksLikeArticle = ID_SUFFIX.containsMatchIn(path) || segs.last().count { it == '-' } >= 5
        if (!looksLikeArticle) return null
        return "$BASE$path"
    }

    private fun categoryOf(url: String): String {
        val segs = URI(url).path.trim('/').split('/').dropLast(1)
        return Html.humanize(segs.lastOrNull() ?: "news")
    }

    override suspend fun loadSection(section: Section, page: Int): List<Article> =
        withContext(Dispatchers.IO) {
            val url = BASE + section.path + if (page > 0) "?page=$page" else ""
            Html.parseListing(
                Html.connect(url).get(), id, BASE,
                { normalizeArticleUrl(it) }, { categoryOf(it) },
            )
        }

    override suspend fun loadArticle(url: String): ArticleDetail = withContext(Dispatchers.IO) {
        Html.parseArticle(Html.connect(url).get(), url, id, " | The Business Standard", categoryOf(url))
    }
}
