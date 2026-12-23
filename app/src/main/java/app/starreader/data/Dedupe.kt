package app.starreader.data

/**
 * The Daily Star sometimes lists one story twice under different folders and ids
 * (e.g. /business/economy/news/x-4365616 and /business/news/x-4365396), so a story is
 * treated as already seen if its headline slug OR its headline text matches. Keys include the
 * source, so the same story on two different sites is never hidden.
 */
object Dedupe {
    private val ID = Regex("-\\d{6,9}$")

    private fun keys(a: Article): List<String> {
        val slug = a.url.trimEnd('/').substringAfterLast('/').replace(ID, "")
        val title = a.title.lowercase().filter { it.isLetterOrDigit() }
        return listOf("${a.source}:s:$slug", "${a.source}:t:$title")
    }

    fun filterNew(existing: Collection<Article>, incoming: List<Article>): List<Article> {
        val seen = HashSet<String>()
        existing.forEach { seen += keys(it) }
        val out = ArrayList<Article>()
        for (a in incoming) {
            val k = keys(a)
            if (k.any { it in seen }) continue
            seen += k
            out += a
        }
        return out
    }
}
