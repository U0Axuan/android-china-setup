package io.github.u0axuan.androidchinasetup

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Image identities are editorially verified. README images are never used as app icons. */
data class UpstreamInfo(val stars: Int? = null, val logo: String = "",
    val readme: String = "", val logoPath: String = "", val version: String = "",
    val license: String? = null, val publishedAt: String = "")

class UpstreamRepository(private val context: Context) {
    // v2 intentionally invalidates the old cache which contained guessed badges/screenshots.
    private val prefs = context.getSharedPreferences("upstream-metadata-v2", Context.MODE_PRIVATE)
    private val lock = Any()
    private fun key(repo: String) = repo.replace("/", "__")

    fun cached(repo: String, logoPath: String = "", catalogId: String = repo): UpstreamInfo {
        if (repo.isBlank()) return UpstreamInfo()
        val json = synchronized(lock) { prefs.getString(key(catalogId), null) } ?: return UpstreamInfo()
        return runCatching {
            val obj = JSONObject(json)
            UpstreamInfo(
                publishedAt = obj.optString("publishedAt"),
                stars = obj.optInt("stars").takeIf { it >= 0 },
                logo = obj.optString("logo").takeIf { logoPath.isNotBlank() &&
                    obj.optString("iconPath") == logoPath }.orEmpty(),
                readme = obj.optString("readme"),
                logoPath = obj.optString("iconPath"), version = obj.optString("version"),
                license = obj.optString("license").takeIf { obj.has("license") }
            )
        }.getOrDefault(UpstreamInfo())
    }

    fun isStale(repo: String): Boolean {
        if (repo.isBlank()) return false
        val last = synchronized(lock) { prefs.getLong(key(repo) + "-release-time", 0L) }
        val elapsed = System.currentTimeMillis() - last
        return elapsed < 0 || elapsed >= 24L * 60 * 60 * 1000
    }

    private fun getJson(address: String): JSONObject {
        require(URL(address).protocol == "https" && URL(address).host == "api.github.com")
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 6000
            connection.readTimeout = 7000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "Android-China-Setup/0.7")
            require(connection.responseCode == 200) { "GitHub HTTP " + connection.responseCode }
            require(connection.contentLengthLong < 0 || connection.contentLengthLong <= 512000)
            val body = connection.inputStream.bufferedReader().use { it.readText().take(512001) }
            require(body.length <= 512000)
            return JSONObject(body)
        } finally { connection.disconnect() }
    }

    private fun verifyCuratedIcon(repo: String, branch: String, path: String): String {
        if (!Catalog.validLogoPath(path) || path.isBlank()) return ""
        val encodedRef = java.net.URLEncoder.encode(branch, "UTF-8")
        val entry = runCatching {
            getJson("https://api.github.com/repos/$repo/contents/$path?ref=$encodedRef")
        }.getOrNull() ?: return ""
        if (entry.optString("type") != "file") return ""
        val size = entry.optLong("size", -1)
        if (size !in 100..350000) return ""
        val raw = entry.optString("download_url")
        val expectedPrefix = "https://raw.githubusercontent.com/$repo/"
        val image = runCatching { URL(raw) }.getOrNull() ?: return ""
        if (image.protocol != "https" || image.host != "raw.githubusercontent.com" ||
            !raw.startsWith(expectedPrefix) || !image.path.endsWith("/$path")) return ""
        return raw
    }

    /** Called on a worker, not from a Compose composition or scrolling callback. */
    fun update(repo: String, logoPath: String = "", preferred: String = "", catalogId: String = repo): UpstreamInfo {
        if (!Regex("""^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$""").matches(repo)) return UpstreamInfo()
        val old = cached(repo, logoPath, catalogId)
        val meta = runCatching { getJson("https://api.github.com/repos/$repo") }.getOrNull()
            ?: return old
        val branch = meta.optString("default_branch", "main").takeIf {
            it.matches(Regex("""[A-Za-z0-9_./-]+""")) && !it.contains("..")
        } ?: "main"

        val logo = if (logoPath.isBlank()) "" else old.logo.ifBlank {
            verifyCuratedIcon(repo, branch, logoPath)
        }
        val (version, publishedAt) = runCatching {
            val release = ApkDownloader(context).release(repo, NetworkOptions(), preferred)
            val files = release.getJSONArray("assets")
            val selector = preferred.takeIf { it.isNotBlank() }?.toRegex()
            val matches = (0 until files.length()).any {
                val name = files.getJSONObject(it).optString("name")
                name.endsWith(".apk", true) && selector?.matches(name) != false
            }
            val tag = release.optString("tag_name").removePrefix("android-mobile-").takeIf { matches && it.length in 1..80 }.orEmpty()
            require(tag.isNotBlank())
            tag to release.optString("published_at")
        }.getOrElse { old.version to old.publishedAt }
        val info = UpstreamInfo(meta.optInt("stargazers_count").takeIf { it >= 0 }, logo, old.readme, logoPath, version,
            publishedAt = publishedAt,
            license = meta.optJSONObject("license")?.optString("spdx_id").orEmpty())
        synchronized(lock) {
            prefs.edit().putString(key(catalogId), JSONObject()
                .put("publishedAt", info.publishedAt)
                .put("stars", info.stars ?: -1)
                .put("logo", info.logo).put("version", info.version)
                .put("iconPath", logoPath).put("license", info.license)
                .put("readme", info.readme).toString())
                .putLong(key(catalogId) + "-release-time", System.currentTimeMillis()).apply()
        }
        return info
    }
}

internal fun UpstreamInfo.releaseDate(zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): java.time.LocalDate? {
    if (version.isBlank() || publishedAt.isBlank()) return null
    return runCatching { java.time.Instant.parse(publishedAt).atZone(zone).toLocalDate() }.getOrNull()
}
