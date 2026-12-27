package app.starreader.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import app.starreader.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tagName: String,
    val name: String,
    val versionCode: Int,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val htmlUrl: String,
)

/**
 * Checks GitHub Releases for BuildConfig.GITHUB_REPO without hitting api.github.com rate limits:
 *  1. Primary: static `releases/latest/download/version.json` served via GitHub's release CDN.
 *  2. Fallback: `releases/latest` web 302 redirect + `expanded_assets/<tag>` HTML.
 *  3. Optional notes enrichment from `releases.atom` when falling back.
 * Downloads & installs newer APKs seamlessly via FileProvider.
 */
object AppUpdater {
    private val ALLOWED_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )

    private val VERSION_CODE_REGEX = Regex("(\\d+)\\s*$")

    private fun validateHttpsUrl(raw: String): URL {
        val url = URL(raw)
        if (url.protocol != "https" || url.host.lowercase() !in ALLOWED_HOSTS) {
            throw IOException("Refusing to connect to untrusted host: ${url.host}")
        }
        return url
    }

    /** Returns a ReleaseInfo if a newer version than BuildConfig.VERSION_CODE is published. */
    suspend fun checkLatest(): ReleaseInfo? = withContext(Dispatchers.IO) {
        val repo = BuildConfig.GITHUB_REPO.trim()
        if (repo.isBlank() || !repo.contains('/')) return@withContext null

        val info = checkViaVersionJson(repo)
            ?: checkViaWebRedirect(repo)
            ?: return@withContext null

        val isNewer = info.versionCode > BuildConfig.VERSION_CODE ||
            (info.versionCode == 0 && info.tagName.isNotBlank() && !info.tagName.endsWith(BuildConfig.VERSION_NAME))
        if (isNewer) info else null
    }

    /** Follows up to 4 HTTPS redirects restricted to ALLOWED_HOSTS and returns response text or null on 404. */
    private fun fetchFollowingAllowedRedirects(startUrl: String, accept: String): String? {
        var current = validateHttpsUrl(startUrl)
        var redirects = 0
        while (true) {
            val conn = (current.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 8_000
                readTimeout = 12_000
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "StarReader/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code == 404) {
                conn.disconnect()
                return null
            }
            if (code in 301..308 && redirects < 4) {
                val loc = conn.getHeaderField("Location").orEmpty()
                conn.disconnect()
                if (loc.isBlank()) return null
                current = validateHttpsUrl(loc)
                redirects++
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                return null
            }
            return try {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }
    }

    /** Primary zero-rate-limit check: reads version.json directly from GitHub's release CDN. */
    private fun checkViaVersionJson(repo: String): ReleaseInfo? {
        val body = runCatching {
            fetchFollowingAllowedRedirects(
                "https://github.com/$repo/releases/latest/download/version.json",
                "application/json",
            )
        }.getOrNull() ?: return null

        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val tag = json.optString("tagName").ifBlank { json.optString("tag_name") }.trim()
        val name = json.optString("name").ifBlank { "Star Reader $tag" }
        val notes = json.optString("notes").trim()
        val apkName = json.optString("apkName").trim()
        val apkSize = json.optLong("apkSizeBytes", 0L)
        val apkUrl = json.optString("apkUrl").trim()
        val htmlUrl = json.optString("htmlUrl").ifBlank {
            "https://github.com/$repo/releases/tag/$tag"
        }
        if (tag.isBlank() || apkUrl.isBlank()) return null
        if (runCatching { validateHttpsUrl(apkUrl) }.isFailure) return null

        val remoteCode = json.optInt("versionCode", 0).takeIf { it > 0 }
            ?: VERSION_CODE_REGEX.find(tag)?.groupValues?.get(1)?.toIntOrNull()
            ?: VERSION_CODE_REGEX.find(apkName.removeSuffix(".apk"))?.groupValues?.get(1)?.toIntOrNull()
            ?: 0

        return ReleaseInfo(
            tagName = tag,
            name = name,
            versionCode = remoteCode,
            notes = notes,
            apkUrl = apkUrl,
            apkName = apkName.ifBlank { apkUrl.substringAfterLast('/') },
            apkSizeBytes = apkSize,
            htmlUrl = htmlUrl,
        )
    }

    /** Fallback zero-rate-limit check using GitHub's public web redirect + expanded_assets HTML. */
    private fun checkViaWebRedirect(repo: String): ReleaseInfo? {
        val latestUrl = validateHttpsUrl("https://github.com/$repo/releases/latest")
        val conn = (latestUrl.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("User-Agent", "StarReader/${BuildConfig.VERSION_NAME}")
        }
        val tag = try {
            val code = conn.responseCode
            if (code == 404) return null
            if (code !in 301..308) return null
            val location = conn.getHeaderField("Location").orEmpty()
            val idx = location.indexOf("/releases/tag/")
            if (idx < 0) return null
            location.substring(idx + "/releases/tag/".length).substringBefore('?').substringBefore('#').trim()
        } finally {
            conn.disconnect()
        }
        if (tag.isBlank()) return null

        val html = fetchFollowingAllowedRedirects(
            "https://github.com/$repo/releases/expanded_assets/$tag",
            "text/html",
        ) ?: return null

        val apkMatch = Regex("href=\"(/[^\"]+/releases/download/[^\"]+\\.apk)\"").find(html) ?: return null
        val path = apkMatch.groupValues[1]
        val apkUrl = "https://github.com$path"
        validateHttpsUrl(apkUrl)
        val apkName = path.substringAfterLast('/')
        val remoteCode = VERSION_CODE_REGEX.find(tag)?.groupValues?.get(1)?.toIntOrNull()
            ?: VERSION_CODE_REGEX.find(apkName.removeSuffix(".apk"))?.groupValues?.get(1)?.toIntOrNull()
            ?: 0

        val atomNotes = runCatching { fetchNotesFromAtom(repo, tag) }.getOrNull().orEmpty()

        return ReleaseInfo(
            tagName = tag,
            name = "Star Reader $tag",
            versionCode = remoteCode,
            notes = atomNotes,
            apkUrl = apkUrl,
            apkName = apkName,
            apkSizeBytes = 0L,
            htmlUrl = "https://github.com/$repo/releases/tag/$tag",
        )
    }

    /** Optional release-notes lookup via GitHub's public Atom feed (no API limit). */
    private fun fetchNotesFromAtom(repo: String, tag: String): String {
        val xml = fetchFollowingAllowedRedirects(
            "https://github.com/$repo/releases.atom",
            "application/atom+xml",
        ) ?: return ""
        val entryRegex = Regex("<entry>[\\s\\S]*?</entry>")
        for (match in entryRegex.findAll(xml)) {
            val entry = match.value
            if (!entry.contains("/releases/tag/$tag")) continue
            val content = Regex("<content[^>]*>([\\s\\S]*?)</content>").find(entry)?.groupValues?.get(1) ?: return ""
            return content
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace(Regex("<[^>]+>"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(400)
        }
        return ""
    }

    /** Downloads the release APK to cacheDir/updates/ while reporting progress (0f..1f). */
    suspend fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Clean previous APKs to keep cache lean.
        dir.listFiles()?.forEach { it.delete() }
        val safeName = release.apkName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "StarReader-update.apk" }
        val target = File(dir, safeName)

        var currentUrl = validateHttpsUrl(release.apkUrl)
        var redirects = 0
        var conn: HttpURLConnection
        while (true) {
            conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "StarReader/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in 301..308 && redirects < 5) {
                val loc = conn.getHeaderField("Location") ?: throw IOException("Broken download redirect")
                conn.disconnect()
                currentUrl = validateHttpsUrl(loc)
                redirects++
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw IOException("Download failed (HTTP $code)")
            }
            break
        }

        try {
            val total = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
            var downloaded = 0L
            conn.inputStream.use { input ->
                FileOutputStream(target).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        if (total > 0L) {
                            onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            if (target.length() < 50_000L) {
                target.delete()
                throw IOException("Downloaded file looks incomplete.")
            }
            onProgress(1f)
            target
        } finally {
            conn.disconnect()
        }
    }

    /** Launches Android's package installer for a downloaded APK, requesting install permission if needed. */
    fun installApk(context: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settingsIntent)
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return true
    }
}
