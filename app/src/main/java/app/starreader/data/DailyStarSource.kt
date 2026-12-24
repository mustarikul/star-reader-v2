package app.starreader.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI

/**
 * The Daily Star has no public RSS feed, so this reads the public HTML pages.
 * Article links end in a numeric id (…/some-headline-4365291).
 */
object DailyStarSource : NewsSource {
    private const val BASE = "https://www.thedailystar.net"
    private val ID_SUFFIX = Regex("-\\d{6,9}$")
    private val STYLE_PATH = Regex("/styles/[^/]+/public/")

    override val id = "ds"
    override val name = "The Daily Star"
    override val shortName = "Daily Star"
    override val latest = Section("Latest", "/todays-news", "ds")
    override val home = Section("Top News", "/top-news", "ds")

    override val categories: List<Category> = listOf(
        Category("Top News", home),
        Category("Latest", latest),
        cat("ds", "Front Page", "/"),
        cat(
            "ds", "News", "/news",
            "Politics" to "/news/politics",
            "Governance" to "/news/governance",
            "Crime and Justice" to "/news/crime-justice",
            "Accidents and Fires" to "/news/accidents-and-fires",
            "Technology" to "/news/technology",
            "Education" to "/news/education",
            "Healthcare" to "/news/healthcare",
            "Environment" to "/news/environment",
            "World" to "/news/world",
        ),
        cat(
            "ds", "Opinion", "/opinion",
            "Editorial" to "/opinion/editorial",
            "Views" to "/opinion/views",
            "Interviews" to "/opinion/interviews",
            "Tribute" to "/opinion/tribute",
        ),
        cat(
            "ds", "Business", "/business",
            "Economy" to "/business/economy",
            "Agriculture" to "/business/agriculture",
            "Industry" to "/business/industries",
            "Startups" to "/business/startups",
            "Global Economy" to "/business/global-economy",
        ),
        cat(
            "ds", "Sports", "/sports",
            "Cricket" to "/sports/cricket",
            "Football" to "/sports/football",
            "Tennis" to "/sports/more-sports/tennis",
            "Other Sports" to "/sports/more-sports",
        ),
        cat(
            "ds", "Lifestyle", "/life-living",
            "Fashion" to "/life-living/fashion-beauty",
            "Relationships" to "/life-living/relationships-family",
            "Health and Wellness" to "/life-living/health-fitness",
            "Food and Recipe" to "/life-living/food-recipes",
            "Travel and Leisure" to "/lifestyle/travelogue",
        ),
        cat(
            "ds", "Culture", "/culture",
            "Entertainment" to "/culture/entertainment",
            "Books and Literature" to "/culture/books-literature",
            "Heritage" to "/culture/heritage",
            "TV & Film" to "/culture/tv-film",
            "Music" to "/culture/music",
            "Theatre & Arts" to "/culture/theatre-arts",
        ),
        cat(
            "ds", "Slow Reads", "/slow-reads",
            "In Focus" to "/slow-reads/focus",
            "Geopolitical Insights" to "/slow-reads/geopolitical-insights",
            "Big Picture" to "/slow-reads/big-picture",
            "Wisdom" to "/slow-reads/wisdom",
            "Unheard Voices" to "/slow-reads/unheard-voices",
        ),
        cat(
            "ds", "Youth", "/youth",
            "Academics" to "/youth/education-0",
            "Career and Skills" to "/youth/careers",
            "Campus Life" to "/youth/campus-life",
            "Off Campus" to "/youth/campus",
            "Pop Culture" to "/youth/pop-culture",
        ),
    )

    override fun normalizeArticleUrl(raw: String): String? {
        if (raw.isBlank()) return null
        val clean = raw.substringBefore('#').substringBefore('?').trimEnd('/')
        val uri = try {
            URI(clean)
        } catch (e: Exception) {
            return null
        }
        val host = uri.host ?: return null
        if (host != "www.thedailystar.net" && host != "thedailystar.net") return null
        val path = uri.path ?: return null
        if (!ID_SUFFIX.containsMatchIn(path)) return null
        if (path.startsWith("/author/") || path.startsWith("/star-multimedia") ||
            path.contains("todays-gallery")
        ) return null
        return "$BASE$path"
    }

    /** Listing thumbnails are tiny; the site serves a larger style of the same file. */
    override fun highRes(url: String): String = STYLE_PATH.replace(url, "/styles/big_580_435/public/")

    private fun categoryOf(url: String): String {
        val segs = URI(url).path.trim('/').split('/').dropLast(1).filter { it != "news" }
        val pick = when {
            segs.size >= 2 -> segs[1]
            segs.size == 1 -> segs[0]
            else -> "news"
        }
        return Html.humanize(pick)
    }

    override suspend fun loadSection(section: Section, page: Int): List<Article> =
        withContext(Dispatchers.IO) {
            // The site's own "Show more" button asks for ?page=1, 2, 3...
            val url = BASE + section.path + if (page > 0) "?page=$page" else ""
            Html.parseListing(
                Html.connect(url).get(), id, BASE,
                { normalizeArticleUrl(it) }, { categoryOf(it) },
            )
        }

    override suspend fun loadArticle(url: String): ArticleDetail = withContext(Dispatchers.IO) {
        Html.parseArticle(Html.connect(url).get(), url, id, " | The Daily Star", categoryOf(url))
    }
}
