package app.starreader.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.HttpStatusException
import org.jsoup.nodes.Document
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URI
import javax.net.ssl.SSLException

/**
 * The Business Standard (English). Reads public pages directly with retry and a WebView
 * fallback for edge/challenge/timeout quirks on mobile networks.
 * Videos, podcasts, galleries, infographics, cartoons and the Bangla edition are left out.
 */
object TbsSource : NewsSource {
    private const val BASE = "https://www.tbsnews.net"
    private const val TITLE_SUFFIX = " | The Business Standard"
    private val ID_SUFFIX = Regex("-\\d{6,9}$")
    private val STYLE_PATH = Regex("(https://www\\.tbsnews\\.net/sites/default/files)/styles/[^/]+/public/")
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

    /** Strips Drupal style path to serve the verified original full-res file on www.tbsnews.net. */
    override fun highRes(url: String): String = STYLE_PATH.replace(url, "$1/")

    private fun cleanEditorialImage(raw: String?): String? {
        val u = raw?.trim()?.takeIf { it.startsWith("http") } ?: return null
        val host = try {
            URI(u).host?.lowercase().orEmpty()
        } catch (_: Exception) {
            return null
        }
        if (host.contains("tbsad.pages.dev") || host.contains("sharethis.com") || host.contains("facebook.com")) {
            return null
        }
        return u
    }

    private fun categoryOf(url: String): String {
        val segs = URI(url).path.trim('/').split('/').dropLast(1)
        return Html.humanize(segs.lastOrNull() ?: "news")
    }

    private fun isChallengeDoc(doc: Document): Boolean {
        val title = doc.title().lowercase()
        if (title.contains("just a moment") || title.contains("attention required")) return true
        val html = doc.html()
        val head = if (html.length > 16_000) html.substring(0, 16_000) else html
        val lower = head.lowercase()
        return lower.contains("challenges.cloudflare.com") || lower.contains("__cf_chl_")
    }

    private suspend fun fetchDoc(url: String): Document {
        try {
            val doc = Html.fetchDocument(url, attempts = 2)
            if (!isChallengeDoc(doc)) return doc
        } catch (e: HttpStatusException) {
            if (e.statusCode != 403 && e.statusCode != 503 && e.statusCode != 429) throw e
        } catch (e: SocketTimeoutException) {
            // Fall through to Chromium/WebView stack on transient socket timeout.
        } catch (e: ConnectException) {
            // Fall through to Chromium/WebView stack on edge connection failure.
        } catch (e: SSLException) {
            // Fall through to Chromium/WebView stack on TLS handshake quirks.
        }
        return CloudflareWebFetcher.fetchDocument(url)
    }

    private fun parseCards(doc: Document): List<Article> {
        val cards = doc.select(".view-todays-news .view-content .card.relative")
        if (cards.isEmpty()) {
            return Html.parseListing(
                doc, id, BASE,
                { normalizeArticleUrl(it) }, { categoryOf(it) },
            )
        }
        val now = System.currentTimeMillis()
        val out = ArrayList<Article>(cards.size)
        for (card in cards) {
            val a = card.selectFirst("h3.card-title > a[href]") ?: continue
            val url = normalizeArticleUrl(a.absUrl("href")) ?: continue
            val title = Html.clean(a.text())
            if (title.isEmpty()) continue
            val img = card.selectFirst("img")
            val rawImg = img?.absUrl("data-src")?.takeIf { it.isNotBlank() }
                ?: img?.absUrl("src")?.takeIf { it.isNotBlank() }
                ?: card.selectFirst("source[data-srcset]")?.attr("data-srcset")
                    ?.substringBefore(',')?.trim()?.substringBefore(' ')
                ?: card.selectFirst("source[srcset]")?.attr("srcset")
                    ?.substringBefore(',')?.trim()?.substringBefore(' ')
            val imageUrl = cleanEditorialImage(rawImg)
            val dateText = Html.clean(card.selectFirst(".card-section > .date")?.text().orEmpty())
            val publishedAt = if (dateText.isNotEmpty()) Html.parseTimeText(dateText, now) else 0L
            out += Article(
                url = url,
                title = title,
                imageUrl = imageUrl,
                category = categoryOf(url),
                source = id,
                publishedAt = publishedAt,
            )
        }
        return Dedupe.filterNew(emptyList(), out).take(90)
    }

    private fun parseArticleDoc(doc: Document, url: String): ArticleDetail {
        fun meta(vararg selectors: String): String? = selectors.firstNotNullOfOrNull { s ->
            doc.selectFirst(s)?.attr("content")?.let { Html.clean(it) }?.takeIf { it.isNotEmpty() }
        }

        val (jsonLdDate, jsonLdAuthor) = Html.extractJsonLdMeta(doc)

        // Never use a global h1: some TBS opinion/feature bodies include an <h1> inside .section-content.
        val rawTitle = doc.selectFirst("article.node > header > h1")?.text()
            ?: doc.selectFirst("[itemprop=headline]")?.text()
            ?: meta("meta[property=og:title]")
            ?: doc.selectFirst("h1")?.text().orEmpty()
        val title = Html.clean(rawTitle.removeSuffix(TITLE_SUFFIX))

        // Note: the real hero <img> carries class "adf-overlay", so exclude only img.adf_overlay_img.
        val heroImg = doc.selectFirst("article.node .featured-image img:not(.adf_overlay_img)")
        val rawHero = heroImg?.absUrl("data-src")?.takeIf { it.isNotBlank() }
            ?: heroImg?.absUrl("src")?.takeIf { it.isNotBlank() }
            ?: meta("meta[property=og:image]")
        val imageUrl = cleanEditorialImage(rawHero)?.let { highRes(it) }

        val standfirst = doc.selectFirst("article.node > h2.intro")?.text()?.let { Html.clean(it) }
            ?.takeIf { it.isNotEmpty() }
            ?: meta("meta[property=og:description]", "meta[name=description]")

        val author = doc.selectFirst(".pane-news-details-left .author-name a")?.text()
            ?.let { Html.clean(it) }?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("article.node > .author-section .author-name a")?.text()
                ?.let { Html.clean(it) }?.takeIf { it.isNotEmpty() }
            ?: jsonLdAuthor

        val rawPublished = meta("meta[property=article:published_time]", "meta[itemprop=datePublished]")
            ?: jsonLdDate
        val published = Html.prettyDate(rawPublished)

        val category = doc.selectFirst("h2.news-details-cat > a")?.text()?.let { Html.clean(it) }
            ?.takeIf { it.isNotEmpty() }
            ?: categoryOf(url)

        val bodyRoot = doc.selectFirst("article.node > div.section-content")
        if (bodyRoot != null) {
            bodyRoot.select(
                "div.hide-for-print,.dfp-tag-wrapper,[id^=dfp-ad-]," +
                    "script,style,noscript,iframe,img.adf_overlay_img,.adf__wrapper,script#adf-marker-tbs",
            ).remove()
            for (h4 in bodyRoot.select("h4")) {
                if (h4.selectFirst("a[href*=news.google.com]") != null) h4.remove()
            }

            val blocks = ArrayList<Block>()
            for (el in bodyRoot.select("h1, h2, h3, p, li, blockquote")) {
                val tag = el.tagName()
                val text = Html.clean(el.text())
                if (text.length < 2) continue
                when (tag) {
                    "h1", "h2", "h3" -> if (text.length in 3..140) blocks += Block(text, heading = true)
                    "li" -> blocks += Block(text, bullet = true)
                    "p" -> {
                        val strongText = el.selectFirst("strong")?.let { Html.clean(it.text()) }
                        val isSubhead = strongText != null &&
                            strongText == text &&
                            text.length in 3..80 &&
                            !text.endsWith('.') &&
                            !text.startsWith("Disclaimer", ignoreCase = true)
                        blocks += Block(text, heading = isSubhead)
                    }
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

        val fallback = Html.parseArticle(doc, url, id, TITLE_SUFFIX, category)
        return fallback.copy(
            title = title.ifBlank { fallback.title },
            imageUrl = cleanEditorialImage(fallback.imageUrl)?.let { highRes(it) } ?: imageUrl,
            standfirst = standfirst ?: fallback.standfirst,
            published = published ?: fallback.published,
            author = author ?: fallback.author,
        )
    }

    override suspend fun loadSection(section: Section, page: Int): List<Article> =
        withContext(Dispatchers.IO) {
            // /latest renders all cards statically on one page; ?page=N returns the exact same cards.
            if (section.path == "/latest" && page > 0) return@withContext emptyList()
            val url = BASE + section.path + if (page > 0) "?page=$page" else ""
            parseCards(fetchDoc(url))
        }

    override suspend fun loadArticle(url: String): ArticleDetail = withContext(Dispatchers.IO) {
        val doc = fetchDoc(url)
        if (doc.body().text().isBlank()) throw IOException("Couldn't read the article text.")
        parseArticleDoc(doc, url)
    }
}
