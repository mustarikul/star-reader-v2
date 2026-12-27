package app.starreader.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.nodes.Document
import java.io.IOException
import java.net.URI

/**
 * New Age (https://www.newagebd.net/), fetched from https://www.newagebd.net/latest.
 * Structure verified against live HTML & structure.json:
 * - Articles match /post/<category>/<id>/<slug>
 * - /latest renders all 87 stories statically with no pagination; /articlelist/<id>/<slug> paginates via ?page=2, 3...
 * - Listing thumbnails use data-src with _medium suffix; hero images are full size (strip _(medium|og) before extension).
 * - Article pages carry generic og:description boilerplate and a "New Age | " title prefix.
 * - Body lives inside div.post-content; inline ads (div.my-2, div-gpt-ad-*) and aside.na-inline-related-box are stripped.
 */
object NewAgeSource : NewsSource {
    private const val BASE = "https://www.newagebd.net"
    private val ARTICLE_URL_RE = Regex("^/post/[^/]+/\\d+/[^/?#]+/?$")
    private val HIGH_RES_RE = Regex("_(?:medium|og)(\\.(?:jpe?g|png|webp))(?=\\?|$)", RegexOption.IGNORE_CASE)
    private val DEFAULT_IMG_RE = Regex("(?i)/files/img/default(?:-md)?\\.(?:jpe?g|png|webp)")
    private const val GENERIC_DESC_PREFIX = "new age, a dhaka-based leading english"
    private val TITLE_PREFIX = "New Age | "
    private val JUNK_BODY_PREFIX = listOf(
        "for all latest news, follow newage",
        "advertisement",
        "read more",
        "also read",
    )

    override val id = "na"
    override val name = "New Age"
    override val shortName = "New Age"
    override val latest = Section("Latest", "/latest", "na")
    override val home = latest

    override val categories: List<Category> = listOf(
        Category("Latest", latest),
        cat("na", "Front Page", "/"),
        cat(
            "na", "Bangladesh", "/articlelist/41/bangladesh",
            "Country" to "/articlelist/49/country",
            "Politics" to "/articlelist/42/politics",
            "Foreign Affairs" to "/articlelist/47/foreign-affairs",
            "Elections" to "/articlelist/44/elections",
            "Education" to "/articlelist/46/education",
            "Environment" to "/articlelist/45/environment-climate-change",
            "Human Rights" to "/articlelist/43/human-rights",
            "Diaspora" to "/articlelist/48/diaspora",
            "Law & Order" to "/articlelist/151/law-order",
        ),
        cat(
            "na", "Business", "/articlelist/29/business-economy",
            "Apparel" to "/articlelist/93/apparel",
            "Banking" to "/articlelist/90/banking",
            "Commodities" to "/articlelist/97/commodities",
            "Power & Energy" to "/articlelist/96/power-energy",
            "Stocks" to "/articlelist/92/stocks",
            "Tax" to "/articlelist/91/tax",
            "Telecom" to "/articlelist/94/telecom",
            "Trade & Commerce" to "/articlelist/95/trade-commerce",
            "Corporate" to "/articlelist/119/corporate",
        ),
        cat(
            "na", "World", "/articlelist/31/world",
            "Asia" to "/articlelist/36/asia",
            "South Asia" to "/articlelist/73/south-asia",
            "Africa" to "/articlelist/75/africa",
            "Europe" to "/articlelist/37/europe",
            "Middle East" to "/articlelist/39/middle-east",
            "Latin America" to "/articlelist/74/latin-america",
            "North America" to "/articlelist/38/north-america",
            "Oceania" to "/articlelist/76/oceania",
        ),
        cat(
            "na", "Sports", "/articlelist/22/sports",
            "Cricket" to "/articlelist/85/cricket",
            "Football" to "/articlelist/86/football",
            "Tennis" to "/articlelist/87/tennis",
            "Chess" to "/articlelist/89/chess",
            "Golf" to "/articlelist/88/golf",
            "Hockey" to "/articlelist/84/hockey",
            "FIFA World Cup 2026" to "/articlelist/117/fifa-world-cup-2026",
        ),
        cat("na", "Editorial", "/articlelist/25/editorial"),
        cat(
            "na", "Timeout", "/articlelist/27/entertainment",
            "Exhibition" to "/articlelist/83/exhibition",
            "Film" to "/articlelist/78/film",
            "Literature" to "/articlelist/82/literature",
            "Music" to "/articlelist/81/music",
            "Television" to "/articlelist/80/television",
            "Theatre" to "/articlelist/79/theatre",
            "OTT" to "/articlelist/77/ott",
        ),
        cat(
            "na", "More", "/articlelist/12/science-n-technology",
            "Health" to "/articlelist/10/health",
            "Campus Bites" to "/articlelist/107/campus-bites",
            "Specials" to "/articlelist/7/new-age-specials",
            "Business Magazine" to "/articlelist/112/new-age-business-magazine",
            "Magazine" to "/articlelist/135/magazine",
            "Supplement" to "/articlelist/136/supplementary",
            rootLabel = "Sci & Tech",
        ),
    )

    override fun normalizeArticleUrl(raw: String): String? {
        if (raw.isBlank()) return null
        val clean = raw.substringBefore('#').substringBefore('?').trimEnd('/')
        val uri = try {
            URI(clean)
        } catch (_: Exception) {
            return null
        }
        val host = uri.host ?: return null
        if (host != "www.newagebd.net" && host != "newagebd.net") return null
        val path = uri.path ?: return null
        if (!ARTICLE_URL_RE.matches(path)) return null
        return "$BASE$path"
    }

    override fun highRes(url: String): String {
        if (DEFAULT_IMG_RE.containsMatchIn(url)) return url
        return HIGH_RES_RE.replace(url, "$1")
    }

    private fun cleanImage(raw: String?): String? {
        val u = raw?.trim()?.takeIf { it.startsWith("http") } ?: return null
        if (u.contains("lazy-empty", ignoreCase = true) || DEFAULT_IMG_RE.containsMatchIn(u)) return null
        return u
    }

    private fun categoryOf(url: String): String {
        val segs = try {
            URI(url).path.trim('/').split('/').filter { it.isNotEmpty() }
        } catch (_: Exception) {
            emptyList()
        }
        return if (segs.size >= 3 && segs[0] == "post") Html.humanize(segs[1]) else "News"
    }

    private fun parseCards(doc: Document): List<Article> {
        val cards = doc.select(".block-area .card-hover")
        if (cards.isEmpty()) {
            return Html.parseListing(
                doc, id, BASE,
                { normalizeArticleUrl(it) }, { categoryOf(it) },
            ).map { a ->
                if (a.imageUrl != null && DEFAULT_IMG_RE.containsMatchIn(a.imageUrl)) a.copy(imageUrl = null) else a
            }
        }
        val now = System.currentTimeMillis()
        val out = ArrayList<Article>(cards.size)
        for (card in cards) {
            val a = card.selectFirst("h4 > a[href]") ?: continue
            val url = normalizeArticleUrl(a.absUrl("href")) ?: continue
            val title = Html.clean(a.text()).ifEmpty { Html.clean(a.attr("title")) }
            if (title.isEmpty()) continue
            val img = card.selectFirst("img")
            val rawImg = img?.absUrl("data-src")?.takeIf { it.isNotBlank() }
                ?: img?.absUrl("src")
            val imageUrl = cleanImage(rawImg)
            val badge = card.selectFirst("span.badge")?.text()?.let { Html.clean(it) }?.takeIf { it.isNotEmpty() }
            val timeEl = card.selectFirst("time")
            val timeText = Html.clean(timeEl?.text().orEmpty())
            val publishedAt = if (timeText.isNotEmpty()) Html.parseTimeText(timeText, now) else 0L
            out += Article(
                url = url,
                title = title,
                imageUrl = imageUrl,
                category = badge ?: categoryOf(url),
                source = id,
                publishedAt = publishedAt,
            )
        }
        return Dedupe.filterNew(emptyList(), out).take(90)
    }

    private fun parseArticleDoc(doc: Document, url: String): ArticleDetail {
        val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")
        val rawTitle = doc.selectFirst("h1.entry-title")?.text()
            ?: ogTitle
            ?: doc.selectFirst("h1")?.text().orEmpty()
        val title = Html.clean(rawTitle.removePrefix(TITLE_PREFIX))

        // Prefer full-size hero figure img over the 700x315 _og.jpg meta image.
        val heroSrc = doc.selectFirst("figure.post-image img")?.absUrl("src")
        val ogImg = doc.selectFirst("meta[property=og:image]")?.attr("content")
        val imageUrl = cleanImage(heroSrc) ?: cleanImage(ogImg)?.let { highRes(it) }

        // Only use real deck/subtitle paragraphs; og:description is generic site boilerplate.
        val deck = doc.selectFirst(".post-title > p.text-black-50")?.text()?.let { Html.clean(it) }
            ?.takeIf { it.isNotEmpty() }
        val metaDesc = doc.selectFirst("meta[property=og:description]")?.attr("content")
            ?.let { Html.clean(it) }
            ?.takeIf { it.isNotEmpty() && !it.lowercase().startsWith(GENERIC_DESC_PREFIX) }
        val standfirst = deck ?: metaDesc

        val (jsonLdDate, jsonLdAuthor) = Html.extractJsonLdMeta(doc)
        val attrBox = doc.selectFirst(".post-atribute")
        val author = attrBox?.selectFirst("span.d-block.d-sm-inline, .text-muted span")
            ?.text()?.let { Html.clean(it) }?.takeIf { it.isNotEmpty() }
            ?: jsonLdAuthor

        val rawTime = attrBox?.selectFirst("time[datetime]")?.attr("datetime")
            ?.takeIf { it.isNotBlank() }
            ?: jsonLdDate
        val published = Html.prettyDate(rawTime)

        val category = doc.selectFirst(".post-title a.btn-na")?.text()?.let { Html.clean(it) }
            ?.takeIf { it.isNotEmpty() }
            ?: categoryOf(url)

        val bodyRoot = doc.selectFirst("div.post-content")
        if (bodyRoot != null) {
            bodyRoot.select(
                "script,style,noscript,iframe,figure,aside,.my-2,.mobile-ad-top-right," +
                    "[id^=div-gpt-ad-],.na-inline-related-box,ins.adsbygoogle,.entry-footer,.hide-for-print",
            ).remove()
            val blocks = ArrayList<Block>()
            for (el in bodyRoot.select("p, h2, h3, li, blockquote")) {
                val tag = el.tagName()
                val text = Html.clean(el.text())
                if (text.length < 2) continue
                val lower = text.lowercase()
                if (JUNK_BODY_PREFIX.any { lower.startsWith(it) }) continue
                when (tag) {
                    "h2", "h3" -> if (text.length in 3..140) blocks += Block(text, heading = true)
                    "li" -> blocks += Block(text, bullet = true)
                    else -> blocks += Block(text)
                }
            }
            val distinct = blocks.distinctBy { it.text }
            if (distinct.isNotEmpty()) {
                return ArticleDetail(
                    url = url,
                    title = title.ifBlank { "Untitled" },
                    imageUrl = imageUrl,
                    category = category,
                    source = id,
                    standfirst = standfirst,
                    published = published,
                    author = author,
                    blocks = distinct,
                )
            }
        }

        // Fallback to shared heuristic if New Age changes its layout.
        val fallback = Html.parseArticle(doc, url, id, "", category)
        val safeStandfirst = fallback.standfirst?.takeUnless {
            it.lowercase().startsWith(GENERIC_DESC_PREFIX)
        }
        return fallback.copy(
            title = fallback.title.removePrefix(TITLE_PREFIX).trim().ifBlank { "Untitled" },
            imageUrl = cleanImage(fallback.imageUrl)?.let { highRes(it) },
            standfirst = safeStandfirst,
            published = published ?: fallback.published,
            author = author ?: fallback.author,
        )
    }

    override suspend fun loadSection(section: Section, page: Int): List<Article> =
        withContext(Dispatchers.IO) {
            // /latest renders all 87 stories statically with no pagination; only /articlelist/* paginates.
            val isPaginated = section.path.startsWith("/articlelist/")
            if (!isPaginated && page > 0) return@withContext emptyList()
            val url = BASE + section.path + if (isPaginated && page > 0) "?page=${page + 1}" else ""
            val doc = CloudflareWebFetcher.fetchDocument(url)
            parseCards(doc)
        }

    override suspend fun loadArticle(url: String): ArticleDetail = withContext(Dispatchers.IO) {
        val doc = CloudflareWebFetcher.fetchDocument(url)
        if (doc.body().text().isBlank()) throw IOException("Couldn't read the article text.")
        parseArticleDoc(doc, url)
    }
}
