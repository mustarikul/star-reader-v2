package app.starreader.data

/** A news site the app can read. Add a new site by implementing this and listing it in [Sources]. */
interface NewsSource {
    val id: String
    val name: String
    val shortName: String
    val categories: List<Category>

    /** Chronological "latest" page, used for the merged All feed. */
    val latest: Section

    /** Primary section shown when filtering the home feed to this source (and merged into All). */
    val home: Section get() = top

    fun normalizeArticleUrl(raw: String): String?

    /** Larger version of a listing thumbnail, if the site offers one. */
    fun highRes(url: String): String = url

    suspend fun loadSection(section: Section, page: Int = 0): List<Article>

    suspend fun loadArticle(url: String): ArticleDetail
}

val NewsSource.top: Section get() = categories.first().root

internal fun cat(
    src: String,
    label: String,
    path: String,
    vararg kids: Pair<String, String>,
    rootLabel: String = "All",
) = Category(
    label = label,
    root = Section(label, path, src),
    children = kids.map { Section(it.first, it.second, src) },
    rootLabel = rootLabel,
)

object Sources {
    /** Virtual section: both sites merged. */
    val ALL = Section("All", "/", "all")

    val all: List<NewsSource> by lazy { listOf(DailyStarSource, TbsSource, NewAgeSource) }

    fun byId(id: String): NewsSource? = all.firstOrNull { it.id == id }

    fun normalize(raw: String): String? = all.firstNotNullOfOrNull { it.normalizeArticleUrl(raw) }

    fun sourceOfUrl(url: String): NewsSource? = all.firstOrNull { it.normalizeArticleUrl(url) != null }

    fun highRes(sourceId: String, url: String): String = byId(sourceId)?.highRes(url) ?: url

    fun categoryOf(section: Section): Category? =
        byId(section.source)?.categories?.firstOrNull { c ->
            c.root == section || section in c.children
        }
}
