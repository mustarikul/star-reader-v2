package app.starreader.data

data class Article(
    val url: String,
    val title: String,
    val imageUrl: String?,
    val category: String,
    /** Id of the NewsSource this came from ("ds", "tbs", or "na"). */
    val source: String,
    /** Publish time in epoch millis, read from the listing card; 0 when unknown. */
    val publishedAt: Long = 0L,
)

data class Block(val text: String, val heading: Boolean = false, val bullet: Boolean = false)

data class ArticleDetail(
    val url: String,
    val title: String,
    val imageUrl: String?,
    val category: String,
    val source: String,
    val standfirst: String?,
    val published: String?,
    val author: String?,
    val blocks: List<Block>,
)

/** One listing page on one site, e.g. "/business/economy" on the Daily Star. */
data class Section(val label: String, val path: String, val source: String) {
    val key: String get() = source + "_" + (if (path == "/") "top" else path.trim('/').replace('/', '_'))
}

/** A top-level menu heading plus its sub-topics. */
data class Category(
    val label: String,
    val root: Section,
    val children: List<Section> = emptyList(),
    /** Label of the chip that shows the heading's own page. */
    val rootLabel: String = "All",
)
