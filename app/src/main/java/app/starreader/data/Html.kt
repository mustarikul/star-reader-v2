package app.starreader.data

import android.os.Build
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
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
        "advertisement", "read more", "also read", "related:",
        "while most comments will be posted", "published comments are readers",
    )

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
        "^(\\d{1,2})\\s+([A-Za-z]{3,9}),?\\s+(\\d{4})(?:,?\\s+(\\d{1,2}):(\\d{2})\\s*([AaPp][Mm]))?",
    )
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    fun connect(url: String) = Jsoup.connect(url)
        .userAgent(UA)
        .header("Accept-Language", "en")
        .timeout(20_000)
        .followRedirects(true)
        .maxBodySize(0)

    fun clean(s: String): String = SPACES.replace(INVISIBLE.replace(s, ""), " ").trim()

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
        return Dedupe.filterNew(emptyList(), articles).take(80)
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

    private fun parseTimeText(text: String, now: Long): Long {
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
                hour = (m.groupValues[4].toIntOrNull() ?: 12) % 12
                minute = m.groupValues[5].toIntOrNull() ?: 0
                if (m.groupValues[6].lowercase() == "pm") hour += 12
            }
            return try {
                LocalDateTime.of(year, month + 1, day, hour, minute)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            } catch (e: Exception) {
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
            for (attr in listOf("src", "data-src", "data-original", "data-lazy-src")) {
                val v = img.absUrl(attr)
                if (v.isNotBlank() && !v.startsWith("data:")) {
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

        val title = clean(
            (meta("meta[property=og:title]") ?: doc.selectFirst("h1")?.text().orEmpty())
                .removeSuffix(titleSuffix),
        )
        val image = meta("meta[property=og:image]")
        val standfirst = meta("meta[property=og:description]", "meta[name=description]")
        val published = prettyDate(
            meta("meta[property=article:published_time]")
                ?: doc.selectFirst("time[datetime]")?.attr("datetime"),
        )
        val author = meta("meta[name=author]")
            ?: doc.select("a[href*=/author/]").firstOrNull()?.text()?.let { clean(it) }?.takeIf { it.isNotEmpty() }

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
     * Link-only items (related stories, most-read lists) are ignored.
     */
    private fun extractBody(doc: Document): List<Block> {
        doc.select("script,style,noscript,nav,footer,form,iframe,figure").remove()
        val isBody = { e: Element ->
            val t = clean(e.text())
            t.length >= 30 &&
                JUNK_PREFIX.none { t.startsWith(it, ignoreCase = true) } &&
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
                if (t.length < 2 || JUNK_PREFIX.any { t.startsWith(it, ignoreCase = true) }) continue
                if (isLinkOnly(n) || (tag == "li" && hasNestedList(n))) continue
                out += Block(t, bullet = tag == "li")
            } else if (t.length in 3..120) {
                out += Block(t, heading = true)
            }
        }
        return out.distinctBy { it.text }
    }

    private fun prettyDate(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return try {
            OffsetDateTime.parse(raw)
                .atZoneSameInstant(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH))
        } catch (e: Exception) {
            raw
        }
    }
}
