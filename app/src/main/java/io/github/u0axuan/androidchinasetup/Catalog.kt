package io.github.u0axuan.androidchinasetup

import android.content.Context
import org.json.JSONArray
import java.net.URI

/**
 * Immutable catalog entries. Snapshot copy is curated and stored in JSON,
 * never fetched or parsed while LazyColumn is scrolling.
 */
data class CatalogApp(
    val name: String,
    val category: String,
    val summary: String,
    val readmeSnapshot: String,
    val homepage: String,
    val readmeUrl: String,
    val repository: String = "",
    val notice: String = "",
    val risk: String = "",
    val downloadMode: String = "auto",
    val preferredApkRegex: String = "",
    val logoPath: String = "",
    val packageName: String = "",
    val releaseVersion: String = "",
    val edition: String = "",
    val apkAssetName: String = "",
    val delistedReason: String = ""
) {
    // Public project statistics are independent of package acquisition and release checks.
    val statsSource: String get() {
        if (repository.isNotBlank()) return repository
        if (packageName == "org.fdroid.fdroid") return "gitlab:fdroid/fdroidclient"
        val source = homepage.removePrefix("https://github.com/").removePrefix("https://api.github.com/repos/")
        return source.takeIf { source != homepage && it.matches(Regex("""[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+""")) &&
            it.split("/").none { part -> part == "." || part == ".." } }.orEmpty()
    }
    val readmeRepository: String get() = statsSource.takeUnless { it.startsWith("gitlab:") }.orEmpty()
    val catalogId: String get() = when {
        edition.isNotEmpty() -> "$repository:$edition"
        repository.isBlank() && statsSource.isNotBlank() -> "stats:$statsSource"
        else -> repository
    }
    val apkSelector: String get() = if (apkAssetName.isEmpty()) preferredApkRegex
        else Regex.escape(apkAssetName).let { "^$it$" }
    val canDownload: Boolean get() =
        delistedReason.isBlank() && repository.isNotBlank() && downloadMode == "auto" && risk != "high"
    val metadataOnly: Boolean get() = externalOnly && repository.isBlank() &&
        statsSource.isNotBlank() && homepage == readmeUrl
    val externalOnly: Boolean get() = !canDownload
}

object Catalog {
    // Cached catalogs and the live feed can predate the new source policy.
    private fun CatalogApp.migrateLegacySource(): CatalogApp = when {
        name == "Via 浏览器" && packageName == "mark.via" &&
            homepage == "https://viayoo.com/" && readmeUrl == "https://github.com/tuyafeng/Via#readme" ->
            copy(packageName = "mark.via.gp", homepage = "https://res.viayoo.com/v1/via-release.apk",
                readmeUrl = "https://play.google.com/store/apps/details?id=mark.via.gp",
                summary = "Via 全球版，轻量简洁的 Android 浏览器。",
                readmeSnapshot = "仅提供全球版官方 APK 和 Google Play 入口。")
        name == "F-Droid" && packageName == "org.fdroid.fdroid" && homepage == "https://f-droid.org/" ->
            copy(homepage = "https://gitlab.com/fdroid/fdroidclient")
        else -> this
    }

    private fun validSource(app: CatalogApp): Boolean {
        val external = app.repository.isEmpty() && app.downloadMode == "external"
        val links = (app.homepage + " " + app.readmeUrl).lowercase()
        if ("via-release-cn.apk" in links) return false
        return when {
            app.name.matches(Regex("""(?i)via(?:\b|浏览器).*""")) || app.packageName.startsWith("mark.via") ||
                "viayoo.com" in links || app.repository.equals("tuyafeng/Via", true) ->
                external && app.packageName == "mark.via.gp" &&
                    app.homepage == "https://res.viayoo.com/v1/via-release.apk" && app.readmeUrl == "https://play.google.com/store/apps/details?id=mark.via.gp"
            app.name == "F-Droid" || app.packageName == "org.fdroid.fdroid" ->
                external && app.packageName == "org.fdroid.fdroid" &&
                    app.homepage == "https://gitlab.com/fdroid/fdroidclient" &&
                    app.readmeUrl == "https://gitlab.com/fdroid/fdroidclient/-/blob/master/README.md"
            else -> true
        }
    }

    const val MAX_CATALOG_BYTES = 256 * 1024
    private val repoPattern = Regex("""^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$""")
    private val highRiskNames = setOf("GhostLock", "DirtyFrag", "KSuRoot", "HelpRoot", "SukiSU Nova")
    /** Only checked-in upstream raster app icons; badges and README images are never guessed. */
    fun validLogoPath(path: String): Boolean =
        path.isBlank() || (path.length <= 220 &&
            !path.startsWith("/") && !path.contains("..") && !path.contains("//") &&
            Regex("""(?:[A-Za-z0-9_./-]+/)?(?:mipmap|drawable)-[a-z0-9_-]+/(?:ic_launcher|launcher_icon)(?:_round)?\.(?:png|webp)""",
                RegexOption.IGNORE_CASE).matches(path))


    val categoryOrder = listOf(
        "日常与效率",
        "游戏与影音",
        "网络与连接",
        "应用与文件",
        "系统与调试",
        "高级与 Root"
    )

    fun grouped(apps: List<CatalogApp>): List<Pair<String, List<CatalogApp>>> {
        val byCategory = apps.groupBy { it.category }
        val ordered = categoryOrder + byCategory.keys.filter { it !in categoryOrder }.sorted()
        return ordered.distinct().mapNotNull { key -> byCategory[key]?.let { key to it } }
    }

    fun read(context: Context): List<CatalogApp> =
        parse(context.assets.open("apps.json").bufferedReader().use { it.readText() })

    private fun validHttps(value: String): Boolean = try {
        val uri = URI(value)
        val host = uri.host.orEmpty()
        uri.scheme.equals("https", ignoreCase = true) &&
            host.isNotBlank() && !host.equals("localhost", true) &&
            uri.userInfo == null && uri.port == -1 &&
            host.contains(".") &&
            !host.matches(Regex("""^\d+(?:\.\d+){3}$"""))
    } catch (_: Exception) {
        false
    }

    /** Same rules for bundled JSON, remote JSON and the CLI validator. */
    fun parse(json: String): List<CatalogApp> {
        require(json.toByteArray(Charsets.UTF_8).size <= MAX_CATALOG_BYTES) {
            "目录超过 256 KiB"
        }
        val raw = JSONArray(json)
        require(raw.length() in 1..300) { "目录数量必须为 1 至 300" }
        val result = (0 until raw.length()).map { index ->
            val item = raw.getJSONObject(index)
            CatalogApp(
                name = item.getString("name"),
                category = item.getString("category"),
                summary = item.getString("summary"),
                readmeSnapshot = item.getString("readmeSnapshot"),
                homepage = item.getString("homepage"),
                readmeUrl = item.getString("readmeUrl"),
                repository = item.optString("repository"),
                notice = item.optString("notice"),
                risk = item.optString("risk"),
                downloadMode = item.optString("downloadMode", "auto"),
                preferredApkRegex = item.optString("preferredApkRegex"),
                logoPath = item.optString("logoPath"),
                packageName = item.optString("packageName"),
                releaseVersion = item.optString("releaseVersion"),
                edition = item.optString("edition"),
                apkAssetName = item.optString("apkAssetName"),
                delistedReason = item.optString("delistedReason")
            ).migrateLegacySource()
        }
        require(result.map { it.name }.distinct().size == result.size) { "应用名称重复" }
        require(result.all { app ->
            app.name.isNotBlank() && app.name.length <= 70 &&
                app.category.isNotBlank() && app.category.length <= 40 &&
                app.summary.isNotBlank() && app.summary.length <= 260 &&
                app.readmeSnapshot.isNotBlank() && app.readmeSnapshot.length <= 900 &&
                app.notice.length <= 200 &&
                validSource(app) && validHttps(app.homepage) && validHttps(app.readmeUrl) &&
                (app.repository.isBlank() || (repoPattern.matches(app.repository) &&
                    app.repository.split("/").all { it != "." && it != ".." && !it.startsWith("-") })) &&
                app.downloadMode in setOf("auto", "external") &&
                app.risk in setOf("", "caution", "high") &&
                app.preferredApkRegex.length <= 160 &&
                validLogoPath(app.logoPath) && app.releaseVersion.length <= 80 &&
                (app.packageName.isEmpty() || app.packageName.matches(Regex("""[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+"""))) &&
                (app.logoPath.isBlank() || app.repository.isNotBlank()) &&
                (app.repository.isNotBlank() || app.downloadMode == "external") &&
                (app.risk != "high" || app.downloadMode == "external") &&
                (app.name !in highRiskNames || app.risk == "high")
        }) { "清单字段或 URL 不符合安全约束" }
        // Legacy caches may contain an ambiguous entry from before the split.
        // Pre-correction caches can still contain the unrelated Compose fork.
        val identified = result.filterNot {
            it.repository.equals("xiaozhuhou233/qplayer-next", ignoreCase = true) ||
                it.repository.equals("zhihu-plus/android", ignoreCase = true) && it.edition.isBlank()
        }
        require(identified.all {
            it.delistedReason.length <= 200 &&
                (it.edition.isBlank() || (it.edition.matches(Regex("[a-z0-9-]{1,30}")) &&
                    it.repository.isNotBlank() && it.packageName.isNotBlank() && it.preferredApkRegex.isEmpty() &&
                    it.apkAssetName.matches(Regex("""[A-Za-z0-9_.+()-]{1,120}\.apk""", RegexOption.IGNORE_CASE)))) &&
                (it.edition.isNotBlank() || it.apkAssetName.isBlank())
        }) { "目录版本缺少独立包名或精确 APK 名称" }
        for (siblings in identified.filter { it.repository.isNotBlank() }.groupBy { it.repository.lowercase() }.values) {
            if (siblings.size <= 1) continue
            require(siblings.all { it.edition.isNotEmpty() } &&
                siblings.distinctBy { it.edition }.size == siblings.size &&
                siblings.distinctBy { it.packageName }.size == siblings.size &&
                siblings.distinctBy { it.apkAssetName.lowercase() }.size == siblings.size
            ) { "同仓库的多个版本必须使用独立标识、包名和 APK" }
        }
        return identified.filter { it.delistedReason.isBlank() }
    }
}
