package io.github.u0axuan.androidchinasetup

import android.content.Context
import android.content.Intent
import android.os.Build
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class NetworkOptions(
    val proxyEnabled: Boolean = false,
    val proxyType: String = "HTTP",
    val proxyHost: String = "",
    val proxyPort: Int = 0
)

data class ReleaseAsset(val url: String, val name: String, val sha256: String?, val size: Long = -1L)

/**
 * Only GitHub-hosted releases are automatically resolved.
 * No untrusted arbitrary download mirror is silently selected.
 */
class ApkDownloader(private val context: Context) {
    private fun connection(url: String, options: NetworkOptions): HttpURLConnection {
        require(URL(url).protocol == "https") { "仅允许 HTTPS 下载" }
        val proxy = options.connectionProxy()
        return (URL(url).openConnection(proxy) as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 25000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Android-China-Setup/0.2")
            setRequestProperty("Accept", "application/vnd.github+json")
        }
    }

    fun findLatestApk(repository: String, options: NetworkOptions, preferredApkRegex: String = "", preview: Boolean = false,
                      verifiedTag: String = ""): ReleaseAsset {
        require(Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$").matches(repository)) { "项目地址不合法" }
        val assets = catalogRelease(repository, options, preferredApkRegex, preview, verifiedTag)
            .getJSONArray("assets")
        val candidates = mutableListOf<JSONObject>()
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val name = asset.optString("name").lowercase()
            if (name.endsWith(".apk") && !name.contains("debug") &&
                !name.contains("source")) {
                candidates.add(asset)
            }
        }
        require(candidates.isNotEmpty()) { "无 APK 发布文件，请访问项目官网" }
        // Prefer normal upstream signatures over distinct F-Droid distribution
        // variants where both kinds exist. Never mix signatures on updates.
        val ordinary = candidates.filter {
            !it.optString("name").contains("fdroid", ignoreCase = true) &&
            !it.optString("name").contains("google-play", ignoreCase = true)
        }
        val pool = ordinary.ifEmpty { candidates }
        val name = ApkVariant.select(pool.map { it.getString("name") }, Build.SUPPORTED_ABIS.toList(), preferredApkRegex)
        val chosen = pool.single { it.getString("name") == name }
        val download = chosen.getString("browser_download_url")
        require(URL(download).host.equals("github.com", true)) { "发布资源来源不是 GitHub" }
        val digest = chosen.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
        return ReleaseAsset(download, chosen.getString("name"), digest, chosen.optLong("size", -1L))
    }

    private class ReleaseLimit : Exception("GitHub 发布接口暂时限流")

    internal fun release(repo: String, options: NetworkOptions, preferred: String, preview: Boolean = false): JSONObject {
        val base = "https://api.github.com/repos/$repo/releases"
        fun read(url: String): String {
            val conn = connection(url, options).apply { connectTimeout = 6500; readTimeout = 9000 }
            try {
                if (conn.responseCode in listOf(403, 429)) throw ReleaseLimit()
                require(conn.responseCode == 200) { "无法获取项目发布信息：HTTP " + conn.responseCode }
                return conn.inputStream.bufferedReader().use { it.readText() }
            } finally { conn.disconnect() }
        }
        if (preview) {
            require(repo == "ppy/osu")
            val list = org.json.JSONArray(read("$base?per_page=30"))
            for (i in 0 until list.length()) {
                val item = list.getJSONObject(i)
                if (item.optBoolean("prerelease") && !item.optBoolean("draft") &&
                    item.optString("tag_name").endsWith("-tachyon") &&
                    (0 until item.getJSONArray("assets").length()).any { n ->
                        item.getJSONArray("assets").getJSONObject(n).optString("name") == "sh.ppy.osulazer.apk"
                    }) return item
            }
            error("上游近期没有可下载的 tachyon 预览版")
        }
        val latest = JSONObject(read("$base/latest"))
        if (preferred.isBlank()) return latest
        val pattern = Regex(preferred)
        fun matches(release: JSONObject): Boolean {
            val assets = release.getJSONArray("assets")
            return (0 until assets.length()).any { pattern.matches(assets.getJSONObject(it).optString("name")) }
        }
        if (matches(latest)) return latest
        // Some multi-platform projects publish separate tags for mobile, TV and desktop.
        for (page in 1..5) {
            val releases = org.json.JSONArray(read("$base?per_page=20&page=$page"))
            for (i in 0 until releases.length()) {
                val item = releases.getJSONObject(i)
                if (!item.optBoolean("prerelease") && !item.optBoolean("draft") && matches(item)) return item
            }
            if (releases.length() < 20) break
        }
        error("未找到包含指定 Android 安装包的正式版本")
    }

    // The public release page carries the same asset links and SHA-256 digests as the API.
    internal fun catalogRelease(repo: String, options: NetworkOptions, preferred: String,
                                preview: Boolean = false, verifiedTag: String = ""): JSONObject {
        val selector = preferred.takeIf { it.isNotBlank() }?.toRegex()
        fun checked(data: JSONObject): JSONObject {
            val files = data.getJSONArray("assets")
            require((0 until files.length()).any {
                val name = files.getJSONObject(it).optString("name")
                name.endsWith(".apk", true) && selector?.matches(name) != false
            }) { "未找到匹配的 Android 安装包" }
            return data
        }
        return try {
            officialLookup(
                api = { checked(release(repo, options, preferred, preview)) },
                web = { checked(webRelease(repo, options, preview)) },
                backup = { checked(SignedIndex.release(context, options, repo, preview, selector)) }
            )
        } catch (failure: IllegalStateException) {
            if (preview || !verifiedTag.matches(Regex("""[vV]?[0-9]+(?:\.[0-9]+){1,4}"""))) throw failure
            checked(JSONObject().put("tag_name", verifiedTag)
                .put("assets", expandedAssets(repo, verifiedTag, options)))
        }
    }

    private fun webRelease(repo: String, options: NetworkOptions, preview: Boolean): JSONObject {
        val base = "https://github.com/$repo/releases"
        val latest = connection(if (preview) base else "$base/latest", options)
        val tag = try {
            latest.connectTimeout = 6500
            latest.readTimeout = 8000
            latest.instanceFollowRedirects = false
            latest.setRequestProperty("Accept", "text/html")
            if (preview) {
                require(repo == "ppy/osu" && latest.responseCode == 200) { "无法读取 osu! 官方预览版列表" }
                val pattern = Regex("""/ppy/osu/releases/tag/(\d{4}\.\d+\.\d+-tachyon)""")
                latest.inputStream.use { org.jsoup.Jsoup.parse(it, "UTF-8", base) }.select("a[href]")
                    .firstNotNullOfOrNull { pattern.matchEntire(it.attr("href"))?.groupValues?.get(1) }
                    ?: error("未找到官方 tachyon 预览版")
            } else {
            require(latest.responseCode in 300..399) { "无法确定官方发布版本" }
            val target = URL(URL("$base/latest"), latest.getHeaderField("Location")).toString()
            require(target.startsWith("$base/tag/")) { "发布版本链接无效" }
            target.removePrefix("$base/tag/")
            }
        } finally { latest.disconnect() }
        return JSONObject().put("tag_name", tag).put("assets", expandedAssets(repo, tag, options))
    }

    private fun expandedAssets(repo: String, tag: String, options: NetworkOptions): org.json.JSONArray {
        val base = "https://github.com/$repo/releases"
        val listing = connection("$base/expanded_assets/$tag", options)
        try {
            listing.connectTimeout = 6500
            listing.readTimeout = 8000
            listing.instanceFollowRedirects = false
            listing.setRequestProperty("Accept", "text/html")
            require(listing.responseCode == 200) { "官方发布文件列表无法读取" }
            val page = listing.inputStream.use { org.jsoup.Jsoup.parse(it, "UTF-8", base) }
            return ReleasePage.assets(page, repo, tag)
        } finally { listing.disconnect() }
    }

    /**
     * Explicit selection is tried first; AUTO probes all configured public
     * sources concurrently and ranks reachable ones by response latency.
     * Checksums come from the official GitHub Release metadata, never mirrors.
     */
    fun download(
        asset: ReleaseAsset,
        options: NetworkOptions,
        selection: SourceSelection,
        progress: (Int) -> Unit,
        sourceStatus: (String) -> Unit,
        checkpoint: () -> Unit = {}
    ): File {
        checkpoint()
        val candidates = DownloadSources.candidates(asset, selection)
        val sources = if (selection.selectedId == DownloadSources.AUTO &&
            candidates.size > 1) {
            val cached = cachedSourceOrder(candidates, options)
            if (cached != null) {
                sourceStatus("使用已缓存的下载源测速结果，不再自动测速")
                cached
            } else {
                sourceStatus("首次测速 ${candidates.size} 个下载源…")
                orderByConnectivity(candidates, options).also { saveSourceOrder(it, candidates, options) }
            }
        } else candidates
        val partial = DownloadJournal(context).partial
        val saved = PartialResponse.read(File(partial.parentFile, "pending.response"))
        val ordered = sources.sortedByDescending { partial.length() > 0 && saved?.matches(asset, it.url) == true }
        var lastError: Exception? = null
        for ((index, source) in ordered.withIndex()) {
            checkpoint()
            sourceStatus("正在尝试：${source.label}（${index + 1}/${ordered.size}）")
            try {
                return try {
                    downloadSingle(asset, source.url, options, progress, checkpoint)
                } catch (_: IOException) {
                    checkpoint()
                    downloadSingle(asset, source.url, options, progress, checkpoint)
                }
            } catch (e: Exception) {
                checkpoint()
                lastError = e
                sourceStatus("${source.label} 下载失败：${e.message}")
            }
        }
        throw lastError ?: IllegalStateException("没有可用的下载源")
    }

    fun rememberBenchmark(asset: ReleaseAsset, options: NetworkOptions,
                          selection: SourceSelection, results: Map<String, ProbeResult>) {
        if (results.isEmpty()) return
        val candidates = DownloadSources.candidates(
            asset, SourceSelection(DownloadSources.AUTO, selection.customs))
        if (candidates.isEmpty()) return
        val ranked = candidates.sortedWith(compareBy<SourceChoice> {
            if (results[it.id]?.latencyMs == null) 1 else 0
        }.thenByDescending { results[it.id]?.throughputKBps ?: -1L }
            .thenBy { results[it.id]?.latencyMs ?: Long.MAX_VALUE })
        saveSourceOrder(ranked, candidates, options)
    }

    private fun speedCacheKey(candidates: List<SourceChoice>, options: NetworkOptions): String =
        (candidates.joinToString("|") {
            it.id + ":" + if (it.id == DownloadSources.OFFICIAL) "https://github.com"
                else it.url.substringBefore("/https://")
        } +
            "|" + options.proxyEnabled + "|" + options.proxyType + "|" +
            options.proxyHost + ":" + options.proxyPort).hashCode().toString()

    internal fun cachedSourceOrder(
        candidates: List<SourceChoice>, options: NetworkOptions
    ): List<SourceChoice>? {
        val prefs = context.getSharedPreferences("download-speed-cache", Context.MODE_PRIVATE)
        val key = speedCacheKey(candidates, options)
        val ids = prefs.getString("ranking-$key", null)?.split(",") ?: return null
        if (ids.size != candidates.size || ids.toSet() != candidates.map { it.id }.toSet())
            return null
        return ids.mapNotNull { id -> candidates.find { it.id == id } }
            .takeIf { it.size == candidates.size }
    }

    private fun saveSourceOrder(
        ranked: List<SourceChoice>, candidates: List<SourceChoice>, options: NetworkOptions
    ) {
        val key = speedCacheKey(candidates, options)
        context.getSharedPreferences("download-speed-cache", Context.MODE_PRIVATE)
            .edit().putString("ranking-$key", ranked.joinToString(",") { it.id }).apply()
    }

    private fun orderByConnectivity(
        candidates: List<SourceChoice>,
        options: NetworkOptions
    ): List<SourceChoice> {
        val service = java.util.concurrent.Executors.newFixedThreadPool(
            candidates.size.coerceAtMost(5))
        return try {
            val jobs = candidates.map { source ->
                source to service.submit<Long> {
                    val start = android.os.SystemClock.elapsedRealtime()
                    val conn = connection(source.url, options).apply {
                        connectTimeout = 5000
                        readTimeout = 5000
                        requestMethod = "HEAD"
                    }
                    try {
                        val code = conn.responseCode
                        if (code !in 200..299) Long.MAX_VALUE
                        else android.os.SystemClock.elapsedRealtime() - start
                    } catch (_: Exception) {
                        Long.MAX_VALUE
                    } finally { conn.disconnect() }
                }
            }
            // A larger mirror list must not add one timeout per queued probe.
            val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(7)
            val scored = jobs.map { (source, future) ->
                val ms = try {
                    future.get((deadline - System.nanoTime()).coerceAtLeast(0L), java.util.concurrent.TimeUnit.NANOSECONDS)
                } catch (_: Exception) {
                    future.cancel(true)
                    Long.MAX_VALUE
                }
                source to ms
            }
            // Fastest valid connection first. Failed mirrors remain fallback;
            // official GitHub is always available as the final alternative.
            scored.sortedWith(compareBy<Pair<SourceChoice, Long>> {
                if (it.second == Long.MAX_VALUE) 1 else 0
            }.thenBy { it.second }
                .thenBy { if (it.first.id == DownloadSources.OFFICIAL) 1 else 0 })
                .map { it.first }
        } finally {
            service.shutdownNow()
        }
    }

    private fun downloadSingle(asset: ReleaseAsset, sourceUrl: String,
        options: NetworkOptions, progress: (Int) -> Unit, checkpoint: () -> Unit): File {
        val journal = DownloadJournal(context)
        val target = journal.partial
        val folder = requireNotNull(target.parentFile).apply { mkdirs() }
        val responseFile = File(folder, "pending.response")
        val saved = PartialResponse.read(responseFile)
        val offset = target.length().takeIf { length ->
            length in 1 until MAX_APK_BYTES && saved?.matches(asset, sourceUrl) == true
        } ?: 0L

        fun connect(start: Long) = connection(sourceUrl, options).apply {
            setRequestProperty("Accept-Encoding", "identity")
            if (start > 0) {
                setRequestProperty("Range", "bytes=$start-")
                saved?.etag?.let { setRequestProperty("If-Range", it) }
            }
        }

        var connection = connect(offset)
        try {
            var code = connection.responseCode
            val range = if (offset > 0 && code == 206) {
                PartialResponse.acceptRange(connection.getHeaderField("Content-Range"),
                    connection.getHeaderField("ETag"), saved?.etag, offset, asset.size)
            } else null
            if (offset > 0 && (code == 416 || (code == 206 && range == null))) {
                connection.disconnect()
                connection = connect(0)
                code = connection.responseCode
            }
            require(code == 200 || range != null) { "下载失败：HTTP $code" }
            val append = range != null
            if (append) android.util.Log.i("AcsDownload", "Resuming from byte $offset")
            val start = if (append) offset else 0L
            val total = range ?: connection.contentLengthLong.takeIf { it > 0 } ?: asset.size
            require(total <= MAX_APK_BYTES) { "文件超过 1GB 限制" }
            require(asset.size <= 0 || total == asset.size) { "安装包大小与官方发布信息不符" }
            if (total > 0) {
                val freeBytes = android.os.StatFs(folder.absolutePath).availableBytes
                require(freeBytes > total - start + 32L * 1024 * 1024) {
                    "手机存储空间不足，下载需要额外预留至少 32MB"
                }
            }
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(32 * 1024)
            if (append) {
                target.inputStream().use { input ->
                    while (true) {
                        checkpoint()
                        val read = input.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                    }
                }
            }
            var count = start
            fun reportProgress() {
                if (total > 0) progress((count * 100 / total).toInt().coerceIn(0, 99))
            }
            FileOutputStream(target, append).use { output ->
                if (!append) {
                    PartialResponse(asset.url, asset.sha256, sourceUrl,
                        PartialResponse.strongTag(connection.getHeaderField("ETag"))).write(responseFile)
                }
                reportProgress()
                connection.inputStream.use { stream ->
                    while (true) {
                        checkpoint()
                        val read = stream.read(buffer)
                        checkpoint()
                        if (read < 0) break
                        count += read
                        if (count > MAX_APK_BYTES || (total > 0 && count > total)) {
                            error("超出文件大小限制")
                        }
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        reportProgress()
                    }
                }
            }
            if (count == 0L || (total > 0 && count != total)) throw IOException("下载内容不完整")
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            asset.sha256?.let { require(actual.equals(it, true)) { "SHA-256 校验失败" } }
            require(context.packageManager.getPackageArchiveInfo(target.absolutePath, 0) != null) {
                "下载内容不是有效的 APK"
            }
            progress(100)
            return target
        } catch (e: Exception) {
            // Network failures can reuse the partial file. Validation failures cannot.
            if (e !is IOException && e !is java.util.concurrent.CancellationException) journal.discardPartial()
            throw e
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val MAX_APK_BYTES = 1024L * 1024 * 1024
    }

    fun requestInstall(file: File) {
        val uri = FileProvider.getUriForFile(context,
            context.packageName + ".fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openInstallSettings() {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
