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
 * Checks GitHub Releases for BuildConfig.GITHUB_REPO and installs newer APKs seamlessly
 * via FileProvider (requires the same signing key across releases).
 */
object AppUpdater {
    private val ALLOWED_HOSTS = setOf(
        "github.com",
        "api.github.com",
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

        val endpoint = validateHttpsUrl("https://api.github.com/repos/$repo/releases/latest")
        val conn = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "StarReader/${BuildConfig.VERSION_NAME}")
        }
        try {
            val code = conn.responseCode
            if (code == 404) return@withContext null
            if (code !in 200..299) throw IOException("GitHub returned HTTP $code")
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name").trim()
            val name = json.optString("name").ifBlank { tag }
            val notes = json.optString("body").trim()
            val htmlUrl = json.optString("html_url").trim()
            val assets = json.optJSONArray("assets") ?: return@withContext null

            var apkUrl = ""
            var apkName = ""
            var apkSize = 0L
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val n = a.optString("name")
                if (n.endsWith(".apk", ignoreCase = true)) {
                    apkName = n
                    apkUrl = a.optString("browser_download_url")
                    apkSize = a.optLong("size", 0L)
                    break
                }
            }
            if (apkUrl.isBlank()) return@withContext null
            // Verify APK download URL is on GitHub HTTPS
            validateHttpsUrl(apkUrl)

            val remoteCode = VERSION_CODE_REGEX.find(tag)?.groupValues?.get(1)?.toIntOrNull()
                ?: VERSION_CODE_REGEX.find(apkName.removeSuffix(".apk"))?.groupValues?.get(1)?.toIntOrNull()
                ?: 0

            val info = ReleaseInfo(
                tagName = tag,
                name = name,
                versionCode = remoteCode,
                notes = notes,
                apkUrl = apkUrl,
                apkName = apkName,
                apkSizeBytes = apkSize,
                htmlUrl = htmlUrl,
            )
            val isNewer = remoteCode > BuildConfig.VERSION_CODE ||
                (remoteCode == 0 && tag.isNotBlank() && !tag.endsWith(BuildConfig.VERSION_NAME))
            if (isNewer) info else null
        } finally {
            conn.disconnect()
        }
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
