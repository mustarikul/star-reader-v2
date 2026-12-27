package app.starreader.data

import android.os.Build
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.HttpStatusException
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Site-independent page reading. Nothing here depends on a site's CSS class names. */
internal object Html {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private val CAPTION = Regex(
        "(?i)\\b(photo|photos|illustration|collage|representational|courtesy|screengrab|file image)\\b",
    )
    private val CSS_URL = Regex("url\\(['\"]?([^'\")]+)['\"]?\\)")
    private val HEADING = Regex("h[1-6]")
    private val KEEP_LOWER = setOf("and", "of", "the", "in", "on", "for", "to")
    private val JUNK_PREFIX = listOf(
        "advertisement", "read more", "also read", "related:", "related news",
        "related stories", "editor's pick", "editors' pick", "follow us on",
        "click here to", "while most comments will be posted",
        "published comments are readers",
    )
    private val JUNK_HEADINGS = setOf(
        "editor's pick", "editors' pick", "editor pick",
        "related news", "related stories", "related articles", "related posts",
        "most read", "most viewed", "most popular", "popular", "popular news",
        "trending", "trending now", "more news", "more stories", "more on this",
        "more on this topic", "also read", "read more", "recommended",
        "you may also like", "latest news", "top news", "advertisement",
        "sponsored", "main navigation", "footer", "comments", "follow us",
        "subscribe", "newsletter", "share this", "print this",
    )
    private val JUNK_HEADING_PREFIXES = listOf(
        "more from ", "read more", "also read", "related:", "editor's pick", "editors' pick",
    )
    private const val NOISE_SELECTORS =
        "script,style,noscript,nav,footer,form,iframe,figure,aside," +
            "[role=complementary],[role=navigation]," +
            "[class*=sidebar],[class*=block-rsi-popular],[class*=most-viewed],[class*=most-read]," +
            "[class*=editors-pick],[class*=editor-pick],[class*=related-news],[class*=related-stories]," +
            "[class*=related-post],[class*=na-inline-related],[class*=hide-for-print]," +
            "[class*=double-line-title],[class*=newsletter],[class*=share-bar],[class*=social-share]," +
            "[class*=sharethis-],[class*=pane-related-news],[class*=pane-most-popular],[class*=related-topic]," +
            "[class*=dfp-tag-wrapper],[class*=adf__wrapper],img.adf_overlay_img," +
            "[class*=advertisement],[class*=ad-slot],[class*=visually-hidden],[class*=sr-only]," +
            "[id*=sidebar],[id*=editors-pick],[id*=most-read],[id*=related-news]," +
            "[id^=div-gpt-ad-],[id^=dfp-ad-],[id=infinite-news-stream],[id=right-sidebar-column]"
    private val JSON_LD_DATE_RE = Regex("\"datePublished\"\\s*:\\s*\"([^\"]+)\"")
    private val PLACEHOLDER_IMG_RE = Regex("(?i)(lazy-empty|placeholder|spacer|blank\\.(?:png|gif)|default(?:-md)?\\.(?:jpe?g|png|webp))")
    private val GENERIC_AUTHORS = setOf("newagebd", "new age", "new age bd")

    // Wire copy (e.g. Reuters on TBS) carries zero-width characters between words.
    private val INVISIBLE = Regex("[\\u200B\\u200C\\u200D\\u2060\\uFEFF\\u00AD]")
    private val SPACES = Regex("[\\s\\u00A0]+")

    // Listing-card time labels: "7 HOUR(s)", "54 MIN(s)" (Daily Star), "20h" (TBS), "20 December 2026".
    private val REL_LONG = Regex(
        "^(\\d+)\\s*(sec|second|min|minute|hour|hr|day|week|month)s?\\b",
        RegexOption.IGNORE_CASE,
    )
    private val REL_SHORT = Regex("^(\\d+)\\s?([mhdw])\\b")
    private val ABS = Regex(
        "^(\\d{1,2})\\s+([A-Za-z]{3,9}),?\\s+(\\d{4})(?:,?\\s+(\\d{1,2}):(\\d{2})\\s*([AaPp][Mm])?)?",
    )
    private val ABS_MDY = Regex(
        "^([A-Za-z]{3,9})\\s+(\\d{1,2}),?\\s+(\\d{4})(?:,?\\s+(\\d{1,2}):(\\d{2})\\s*([AaPp][Mm])?)?",
    )
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    fun connect(url: String) = Jsoup.connect(url)
        .userAgent(UA)
        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        .header("Accept-Language", "en-US,en;q=0.9")
        .timeout(20_000)
        .followRedirects(true)
        .maxBodySize(0)

    suspend fun fetchDocument(url: String, attempts: Int = 2): Document {
        var lastError: IOException? = null
        for (i in 0 until attempts.coerceAtLeast(1)) {
            try {
                return connect(url).get()
            } catch (e: HttpStatusException) {
                throw e
            } catch (e: SocketTimeoutException) {
                lastError = e
            } catch (e: ConnectException) {
                lastError = e
            } catch (e: IOException) {
                lastError = e
            }
            if (i + 1 < attempts) delay(350)
        }
        throw lastError ?: IOException("Couldn't reach the site.")
    }

    fun clean(s: String): String = SPACES.replace(INVISIBLE.replace(s, ""), " ").trim()

    private fun normalizeApostrophes(s: String): String =
        s.replace('\u2019', '\'').replace('\u2018', '\'')

    private fun isJunkPrefix(text: String): Boolean {
        val norm = normalizeApostrophes(text).lowercase(Locale.ENGLISH)
        return JUNK_PREFIX.any { norm.startsWith(it) }
    }

    private fun isJunkHeading(text: String): Boolean {
        val norm = normalizeApostrophes(text).lowercase(Locale.ENGLISH).trimEnd(':', ' ')
        if (norm in JUNK_HEADINGS) return true
        return JUNK_HEADING_PREFIXES.any { norm.startsWith(it) }
    }

    /** "crime-justice" -> "Crime Justice", "rmg" -> "RMG". */
    fun humanize(segment: String): String =
        segment.split('-').filter { it.isNotEmpty() }.joinToString(" ") { w ->
            when {
                w in KEEP_LOWER -> w
                w.length <= 3 && w.all { it.isLetter() } -> w.uppercase()
                else -> w.replaceFirstChar { it.uppercase() }
            }
        }

    // ---------- Listings ----------

    /**
     * Finds every article link on a listing page. A headline is the text of a heading that
     * contains (or wraps) the link; image-caption links ("Photo: ...") are never used as titles.
     * The publish time comes from the label inside the same card.
     */
    fun parseListing(
        doc: Document,
        sourceId: String,
        base: String,
        normalize: (String) -> String?,
        categoryOf: (String) -> String,
        now: Long = System.currentTimeMillis(),
    ): List<Article> {
        class Draft {
            var heading = ""
            var plain = ""
            var image: String? = null
            var time = 0L
        }

        val drafts = LinkedHashMap<String, Draft>()
        for (a in doc.select("a[href]")) {
            val url = normalize(a.absUrl("href")) ?: continue
            val d = drafts.getOrPut(url) { Draft() }
            if (d.image == null) d.image = imageOf(a, base)
            if (d.time == 0L) d.time = findTime(cardOf(a, normalize), now)

            val h = a.selectFirst("h1,h2,h3,h4,h5,h6")
                ?: a.parents().firstOrNull { HEADING.matches(it.tagName()) }
            if (h != null) {
                val t = clean(h.text())
                if (d.heading.isEmpty() && t.length >= 15) d.heading = t
            } else if (d.plain.isEmpty()) {
                val t = clean(a.text())
                if (t.length >= 15 && !CAPTION.containsMatchIn(t) && !t.startsWith("/") && !t.contains("://")) {
                    d.plain = t
                }
            }
        }
        val articles = drafts.mapNotNull { (url, d) ->
            val title = d.heading.ifEmpty { d.plain }
            if (title.isEmpty()) null else Article(url, title, d.image, categoryOf(url), sourceId, d.time)
        }
        return Dedupe.filterNew(emptyList(), articles).take(90)
    }

    /** Largest ancestor of the link that still contains only that one article. */
    private fun cardOf(a: Element, normalize: (String) -> String?): Element {
        var card: Element = a
        var cur: Element? = a.parent()
        var depth = 0
        while (cur != null && depth < 5) {
            val urls = cur.select("a[href]").mapNotNull { normalize(it.absUrl("href")) }.toSet()
            if (urls.size > 1) break
            card = cur
            cur = cur.parent()
            depth++
        }
        return card
    }

    private fun findTime(card: Element, now: Long): Long {
        for (e in card.select("*")) {
            val own = clean(e.ownText())
            if (own.length !in 2..40) continue
            val t = parseTimeText(own, now)
            if (t > 0L) return t
        }
        return 0L
    }

    internal fun parseTimeText(text: String, now: Long = System.currentTimeMillis()): Long {
        REL_LONG.find(text)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: return 0L
            val unit = when (m.groupValues[2].lowercase()) {
                "sec", "second" -> 1_000L
                "min", "minute" -> 60_000L
                "hour", "hr" -> 3_600_000L
                "day" -> 86_400_000L
                "week" -> 7 * 86_400_000L
                else -> 30 * 86_400_000L
            }
            return now - n * unit
        }
        REL_SHORT.find(text)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: return 0L
            val unit = when (m.groupValues[2]) {
                "m" -> 60_000L
                "h" -> 3_600_000L
                "d" -> 86_400_000L
                else -> 7 * 86_400_000L
            }
            return now - n * unit
        }
        ABS.find(text)?.let { m ->
            val month = MONTHS.indexOfFirst { m.groupValues[2].lowercase().startsWith(it) }
            if (month < 0) return 0L
            val day = m.groupValues[1].toIntOrNull() ?: return 0L
            val year = m.groupValues[3].toIntOrNull() ?: return 0L
            var hour = 12
            var minute = 0
            if (m.groupValues[4].isNotEmpty()) {
                hour = m.groupValues[4].toIntOrNull() ?: 12
                minute = m.groupValues[5].toIntOrNull() ?: 0
                val ampm = m.groupValues[6].lowercase()
                if (ampm == "pm" && hour < 12) hour += 12
                if (ampm == "am" && hour == 12) hour = 0
            }
            return try {
                LocalDateTime.of(year, month + 1, day, hour, minute)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            } catch (_: Exception) {
                0L
            }
        }
        ABS_MDY.find(text)?.let { m ->
            val month = MONTHS.indexOfFirst { m.groupValues[1].lowercase().startsWith(it) }
            if (month < 0) return 0L
            val day = m.groupValues[2].toIntOrNull() ?: return 0L
            val year = m.groupValues[3].toIntOrNull() ?: return 0L
            var hour = 12
            var minute = 0
            if (m.groupValues[4].isNotEmpty()) {
                hour = m.groupValues[4].toIntOrNull() ?: 12
                minute = m.groupValues[5].toIntOrNull() ?: 0
                val ampm = m.groupValues[6].lowercase()
                if (ampm == "pm" && hour < 12) hour += 12
                if (ampm == "am" && hour == 12) hour = 0
            }
            return try {
                LocalDateTime.of(year, month + 1, day, hour, minute)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            } catch (_: Exception) {
                0L
            }
        }
        return 0L
    }

    private fun absolute(u: String, base: String): String = when {
        u.startsWith("http") -> u
        u.startsWith("//") -> "https:$u"
        u.startsWith("/") -> base + u
        else -> ""
    }

    /** Handles plain, lazy-loaded (data-src), srcset, <picture> and CSS background images. */
    fun imageOf(root: Element, base: String): String? {
        var src: String? = null
        val img = root.selectFirst("img")
        if (img != null) {
            // Prefer real lazy-loaded URLs over placeholder src values (e.g. lazy-empty.png).
            for (attr in listOf("data-src", "data-original", "data-lazy-src", "src")) {
                val v = img.absUrl(attr)
                if (v.isNotBlank() && !v.startsWith("data:") && !PLACEHOLDER_IMG_RE.containsMatchIn(v)) {
                    src = v
                    break
                }
            }
            if (src == null) {
                for (attr in listOf("srcset", "data-srcset")) {
                    val first = img.attr(attr).substringBefore(',').trim().substringBefore(' ')
                    if (first.isNotBlank()) {
                        src = absolute(first, base)
                        break
                    }
                }
            }
        }
        if (src.isNullOrBlank()) {
            val first = root.selectFirst("source[srcset]")?.attr("srcset")
                ?.substringBefore(',')?.trim()?.substringBefore(' ')
            if (!first.isNullOrBlank()) src = absolute(first, base)
        }
        if (src.isNullOrBlank()) {
            val style = root.selectFirst("[style*=url]")?.attr("style")
            val m = style?.let { CSS_URL.find(it) }
            if (m != null) src = absolute(m.groupValues[1], base)
        }
        // Android can only decode AVIF from API 31; older devices get the original file.
        if (src != null && Build.VERSION.SDK_INT < 31) src = src.removeSuffix(".avif")
        return src?.takeIf { it.startsWith("http") }
    }

    // ---------- Article pages ----------

    private fun extractAuthorName(value: Any?): String? = when (value) {
        is String -> clean(value).takeIf { it.isNotEmpty() && it.lowercase(Locale.ENGLISH) !in GENERIC_AUTHORS }
        is JSONObject -> clean(value.optString("name"))
            .takeIf { it.isNotEmpty() && it.lowercase(Locale.ENGLISH) !in GENERIC_AUTHORS }
        is JSONArray -> (0 until value.length()).firstNotNullOfOrNull { idx ->
            extractAuthorName(value.opt(idx))
        }
        else -> null
    }

    internal fun extractJsonLdMeta(doc: Document): Pair<String?, String?> {
        var foundDate: String? = null
        var foundAuthor: String? = null

        fun inspect(node: Any?, preferArticle: Boolean) {
            when (node) {
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        inspect(node.opt(i), preferArticle)
                    }
                }
                is JSONObject -> {
                    val type = node.opt("@type")?.toString().orEmpty()
                    val isArticle = type.contains("Article", ignoreCase = true) ||
                        type.contains("BlogPosting", ignoreCase = true)
                    if (isArticle || !preferArticle) {
                        val d = node.optString("datePublished").takeIf { it.isNotBlank() }
                        if (d != null && (foundDate == null || isArticle)) {
                            foundDate = clean(d)
                        }
                        val a = extractAuthorName(node.opt("author"))
                        if (a != null && (foundAuthor == null || isArticle)) {
                            foundAuthor = a
                        }
                    }
                    val graph = node.opt("@graph")
                    if (graph != null) inspect(graph, true)
                }
            }
        }

        for (script in doc.select("script[type=application/ld+json]")) {
            val raw = script.data().trim()
            if (raw.isEmpty()) continue
            try {
                val parsed = JSONTokener(raw).nextValue()
                inspect(parsed, true)
                if (foundDate == null) inspect(parsed, false)
            } catch (_: Exception) {
                if (foundDate == null) {
                    foundDate = JSON_LD_DATE_RE.find(raw)?.groupValues?.getOrNull(1)?.let { clean(it) }
                }
            }
            if (foundDate != null && foundAuthor != null) break
        }
        return foundDate to foundAuthor
    }

    fun parseArticle(
        doc: Document,
        url: String,
        sourceId: String,
        titleSuffix: String,
        category: String,
    ): ArticleDetail {
        fun meta(vararg selectors: String): String? = selectors.firstNotNullOfOrNull { s ->
            doc.selectFirst(s)?.attr("content")?.let { clean(it) }?.takeIf { it.isNotEmpty() }
        }

        // Read JSON-LD BEFORE extractBody strips <script> tags so Daily Star dates & authors are accurate.
        val (jsonLdDate, jsonLdAuthor) = extractJsonLdMeta(doc)

        val title = clean(
            (meta("meta[property=og:title]") ?: doc.selectFirst("h1")?.text().orEmpty())
                .removeSuffix(titleSuffix),
        )
        val image = meta("meta[property=og:image]")
        val standfirst = meta("meta[property=og:description]", "meta[name=description]")

        // Never pick a bare doc.selectFirst("time[datetime]") because Daily Star puts Editor's Pick sidebar first.
        val rawPublished = meta(
            "meta[property=article:published_time]",
            "meta[name=publish-date]",
            "meta[itemprop=datePublished]",
            "meta[property=og:article:published_time]",
        ) ?: jsonLdDate
            ?: doc.selectFirst(
                "article time[datetime], main time[datetime], [class*=node-content] time[datetime], " +
                    "[class*=article-meta] time[datetime], [class*=byline] time[datetime]",
            )?.attr("datetime")
        val published = prettyDate(rawPublished)

        val author = meta("meta[name=author]", "meta[property=article:author]")
            ?: jsonLdAuthor
            ?: doc.selectFirst("article a[href*=/author/], [class*=node-content] a[href*=/author/], a[href*=/author/]")
                ?.text()?.let { clean(it) }?.takeIf { it.isNotEmpty() }

        val blocks = extractBody(doc)
        if (blocks.isEmpty()) throw IOException("Couldn't read the article text.")

        return ArticleDetail(
            url = url,
            title = title.ifBlank { "Untitled" },
            imageUrl = image,
            category = category,
            source = sourceId,
            standfirst = standfirst,
            published = published,
            author = author,
            blocks = blocks,
        )
    }

    private fun isLinkOnly(e: Element): Boolean {
        val t = e.text().trim()
        return t.isNotEmpty() && e.select("a").text().trim() == t
    }

    private fun hasNestedList(e: Element): Boolean =
        e.children().any { it.tagName() == "ul" || it.tagName() == "ol" }

    /**
     * Finds the article body without class names: take the longest paragraph or bullet, then
     * climb to the smallest ancestor holding ~80% of all paragraph/bullet text on the page.
     * Sidebar widgets (Editor's Pick, Related News, nav/footer) and link-only items are removed.
     */
    private fun extractBody(doc: Document): List<Block> {
        doc.select(NOISE_SELECTORS).remove()
        val isBody = { e: Element ->
            val t = clean(e.text())
            t.length >= 30 &&
                !isJunkPrefix(t) &&
                !isLinkOnly(e) &&
                !(e.tagName() == "li" && hasNestedList(e))
        }
        val items = doc.select("p, li").filter(isBody)
        if (items.isEmpty()) return emptyList()

        val total = items.sumOf { clean(it.text()).length }
        var container: Element = items.maxByOrNull { clean(it.text()).length }?.parent() ?: return emptyList()
        while (true) {
            val sum = container.select("p, li").filter(isBody).sumOf { clean(it.text()).length }
            val parent = container.parent()
            if (sum >= total * 0.8 || parent == null) break
            container = parent
        }

        val nodes = container.select("p, li, h2, h3")
        val first = nodes.indexOfFirst { (it.tagName() == "p" || it.tagName() == "li") && isBody(it) }
        val last = nodes.indexOfLast { (it.tagName() == "p" || it.tagName() == "li") && isBody(it) }
        if (first < 0) return emptyList()

        val out = ArrayList<Block>()
        for (n in nodes.subList(first, last + 1)) {
            val tag = n.tagName()
            val t = clean(n.text())
            if (t.isEmpty()) continue
            if (tag == "p" || tag == "li") {
                if (t.length < 2 || isJunkPrefix(t)) continue
                if (isLinkOnly(n) || (tag == "li" && hasNestedList(n))) continue
                out += Block(t, bullet = tag == "li")
            } else if (t.length in 3..120 && !isJunkHeading(t)) {
                out += Block(t, heading = true)
            }
        }
        return out.distinctBy { it.text }
    }

    internal fun prettyDate(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = clean(raw)
        val outFmt = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)
        return try {
            OffsetDateTime.parse(trimmed)
                .atZoneSameInstant(ZoneId.systemDefault())
                .format(outFmt)
        } catch (_: Exception) {
            try {
                Instant.parse(trimmed)
                    .atZone(ZoneId.systemDefault())
                    .format(outFmt)
            } catch (_: Exception) {
                try {
                    LocalDateTime.parse(trimmed)
                        .atZone(ZoneId.systemDefault())
                        .format(outFmt)
                } catch (_: Exception) {
                    try {
                        LocalDate.parse(trimmed)
                            .format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))
                    } catch (_: Exception) {
                        trimmed
                    }
                }
            }
        }
    }
}
