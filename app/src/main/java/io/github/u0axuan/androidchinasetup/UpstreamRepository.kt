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
                stars = obj.optInt("stars", -1).takeIf { it >= 0 },
                logo = obj.optString("logo").takeIf { logoPath.isNotBlank() &&
                    obj.optString("iconPath") == logoPath }.orEmpty(),
                readme = obj.optString("readme"),
                logoPath = obj.optString("iconPath"), version = obj.optString("version"),
                license = obj.optString("license").takeIf { obj.has("license") }
            )
        }.getOrDefault(UpstreamInfo())
    }

    fun isStale(repo: String, installed: Boolean): Boolean {
        if (repo.isBlank()) return false
        val last = synchronized(lock) { prefs.getLong(key(repo) + "-verified-release-time", 0L) }
        return needsReleaseCheck(last, System.currentTimeMillis(), installed)
    }

    private fun getJson(address: String, options: NetworkOptions): JSONObject {
        require((URL(address).protocol == "https" && URL(address).host == "api.github.com") ||
            address == "https://gitlab.com/api/v4/projects/fdroid%2Ffdroidclient")
        val connection = URL(address).openConnection(options.connectionProxy()) as HttpURLConnection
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

    private fun verifyCuratedIcon(repo: String, branch: String, path: String, options: NetworkOptions): String {
        if (!Catalog.validLogoPath(path) || path.isBlank()) return ""
        val encodedRef = java.net.URLEncoder.encode(branch, "UTF-8")
        val entry = runCatching {
            getJson("https://api.github.com/repos/$repo/contents/$path?ref=$encodedRef", options)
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

    internal fun projectStats(source: String, id: String, options: NetworkOptions): UpstreamInfo {
        val old = cached(source, catalogId = id)
        val gitlab = source == "gitlab:fdroid/fdroidclient"
        if (!gitlab && !source.matches(Regex("""[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"""))) return old
        val data = runCatching {
            officialLookup(api = {
                if (gitlab) {
                    val json = getJson("https://gitlab.com/api/v4/projects/fdroid%2Ffdroidclient", options)
                    JSONObject().put("stargazers_count", json.getInt("star_count"))
                } else getJson("https://api.github.com/repos/$source", options).also {
                    require(it.getString("full_name").equals(source, true))
                }
            }, web = { SignedIndex.item(context, options, source).getJSONObject("meta") })
        }.getOrNull() ?: return old
        val stars = data.optInt("stargazers_count", -1).takeIf { it >= 0 } ?: return old
        val license = data.optJSONObject("license")?.optString("spdx_id")
        val saved = JSONObject().put("stars", stars).put("license", license)
        synchronized(lock) {
            prefs.edit().putString(key(id), saved.toString())
                .putLong(key(id) + "-verified-release-time", System.currentTimeMillis()).apply()
        }
        return UpstreamInfo(stars = stars, license = license)
    }

    /** Called on a worker, not from a Compose composition or scrolling callback. */
    fun update(repo: String, logoPath: String = "", preferred: String = "", catalogId: String = repo, options: NetworkOptions = NetworkOptions()): UpstreamInfo {
        if (!Regex("""^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$""").matches(repo)) return UpstreamInfo()
        val old = cached(repo, logoPath, catalogId)
        val fetched = runCatching {
            val release = ApkDownloader(context).catalogRelease(repo, options, preferred)
            val files = release.getJSONArray("assets")
            val selector = preferred.takeIf { it.isNotBlank() }?.toRegex()
            val matches = (0 until files.length()).any {
                val name = files.getJSONObject(it).optString("name")
                name.endsWith(".apk", true) && selector?.matches(name) != false
            }
            val tag = release.optString("tag_name").removePrefix("android-mobile-").takeIf { matches && it.length in 1..80 }.orEmpty()
            require(tag.isNotBlank())
            apkVersionForTag(repo, tag) to release.optString("published_at")
        }.getOrNull()
        val meta = runCatching {
            officialLookup(api = { getJson("https://api.github.com/repos/$repo", options) },
                web = { SignedIndex.item(context, options, repo).getJSONObject("meta") })
        }.getOrNull()
        val branch = meta?.optString("default_branch", "main")?.takeIf {
            it.matches(Regex("""[A-Za-z0-9_./-]+""")) && !it.contains("..")
        } ?: "main"
        val logo = if (logoPath.isBlank()) "" else old.logo.ifBlank {
            verifyCuratedIcon(repo, branch, logoPath, options)
        }
        val info = old.copy(
            stars = meta?.optInt("stargazers_count", -1)?.takeIf { it >= 0 } ?: old.stars,
            logo = logo, logoPath = logoPath,
            version = fetched?.first ?: old.version,
            publishedAt = fetched?.second?.takeUnless { it.isBlank() && fetched.first == old.version } ?: old.publishedAt,
            license = if (meta == null) old.license else meta.optJSONObject("license")?.optString("spdx_id").orEmpty()
        )
        synchronized(lock) {
            val editor = prefs.edit().putString(key(catalogId), JSONObject()
                .put("publishedAt", info.publishedAt)
                .put("stars", info.stars ?: -1)
                .put("logo", info.logo).put("version", info.version)
                .put("iconPath", logoPath).put("license", info.license)
                .put("readme", info.readme).toString())
            if (fetched != null) {
                editor.putLong(key(catalogId) + "-verified-release-time", System.currentTimeMillis())
            } else {
                editor.remove(key(catalogId) + "-verified-release-time")
            }
            editor.apply()
        }
        return info
    }
}

internal fun UpstreamInfo.releaseDate(zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): java.time.LocalDate? {
    if (version.isBlank() || publishedAt.isBlank()) return null
    return runCatching { java.time.Instant.parse(publishedAt).atZone(zone).toLocalDate() }.getOrNull()
}

internal fun needsReleaseCheck(last: Long, now: Long, installed: Boolean): Boolean {
    val ttl = if (installed) 60 * 60_000L else 24 * 60 * 60_000L
    return last <= 0 || now < last || now - last >= ttl
}

internal fun UpstreamInfo.withCatalogVersion(snapshot: String): UpstreamInfo {
    // Never attach the cached publication date to another version.
    if (snapshot.isBlank() || (version.isNotBlank() && !AppVersions(version, snapshot).canInstall)) return this
    return copy(version = snapshot, publishedAt = "")
}

internal fun refreshTargets(apps: List<CatalogApp>, installed: Set<String>, visible: Set<String>) =
    apps.filter { it.statsSource.isNotBlank() && (it.catalogId in visible || it.packageName in installed) }

// Only translate releases whose package version was verified in the signed APK.
internal fun apkVersionForTag(repo: String, tag: String): String = when (repo to tag) {
    "iisu-network/iiSU" to "0.0.7.5" -> "0.1.6.1"
    else -> tag
}
