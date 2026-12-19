package io.github.u0axuan.androidchinasetup

import android.content.Context
import android.content.pm.PackageManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.util.Base64

internal object SignedIndex {
    private const val URL_INDEX = "https://raw.githubusercontent.com/U0Axuan/android-china-setup/acs-index/index.txt"
    private var cache: JSONObject? = null
    private var refreshed = 0L
    private var failed = 0L
    private var lastOptions: NetworkOptions? = null
    private var lastSource = ""

    internal fun verify(text: String, key: PublicKey, now: Long, floor: Long): JSONObject {
        val payload = text.substringBefore('.')
        require(payload.startsWith("ACS-index-v1:"))
        val verifier = Signature.getInstance(if (key.algorithm == "EC") "SHA256withECDSA" else "SHA256withRSA")
        verifier.initVerify(key)
        verifier.update(payload.toByteArray(Charsets.US_ASCII))
        require(verifier.verify(Base64.getDecoder().decode(text.substringAfter('.'))))
        val json = JSONObject(String(Base64.getDecoder().decode(payload.substringAfter(':')), Charsets.UTF_8))
        val time = json.getLong("time")
        require(time >= floor && time in (now - 43200)..(now + 300))
        json.getJSONObject("items")
        return json
    }

    @Suppress("DEPRECATION")
    private fun publicKey(context: Context): PublicKey {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val cert = requireNotNull(info.signingInfo).apkContentsSigners.single().toByteArray()
        return CertificateFactory.getInstance("X.509").generateCertificate(cert.inputStream()).publicKey
    }

    private fun routes(context: Context, options: NetworkOptions, url: String): List<String> {
        val prefs = context.getSharedPreferences("preferences", Context.MODE_PRIVATE)
        val id = prefs.getString("sourceId", "auto") ?: "auto"
        val custom = DownloadSources.fromJson(prefs.getString("customSources", "[]") ?: "[]")
        val choices = DownloadSources.verifiedRoutes(url, SourceSelection(id, custom))
        val ranked = if (id == DownloadSources.AUTO)
            ApkDownloader(context).cachedSourceOrder(choices, options) else null
        return orderedUrls(choices, ranked, url)
    }

    // Some APK mirrors reject raw files. Keep independent raw fallbacks after benchmark winners.
    internal fun orderedUrls(choices: List<SourceChoice>, ranked: List<SourceChoice>?, url: String): List<String> {
        val raw = listOf("ghproxy-org", "ednovas", "dpik", "yylx")
            .mapNotNull { id -> choices.find { it.id == id } }
        val mirrors = choices.filter { it.id != DownloadSources.OFFICIAL }
        val fastest = ranked.orEmpty().filter { it.id != DownloadSources.OFFICIAL }.take(3)
        return (fastest + raw + mirrors).map { it.url }.distinct().take(5) + url
    }

    private fun bytes(url: String, options: NetworkOptions, limit: Int): ByteArray {
        val conn = URL(url).openConnection(options.connectionProxy()) as HttpURLConnection
        try {
            conn.connectTimeout = 2500
            conn.readTimeout = 3500
            conn.useCaches = false
            conn.setRequestProperty("User-Agent", "Android-China-Setup")
            require(conn.responseCode == 200 && conn.url.protocol == "https" && conn.contentLengthLong <= limit)
            return conn.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(output.size() + n <= limit)
                    output.write(buffer, 0, n)
                }
                output.toByteArray()
            }
        } finally { conn.disconnect() }
    }

    @Synchronized
    private fun load(context: Context, options: NetworkOptions): JSONObject {
        val now = System.currentTimeMillis() / 1000
        val prefs = context.getSharedPreferences("preferences", Context.MODE_PRIVATE)
        val source = prefs.getString("sourceId","auto").orEmpty() + prefs.getString("customSources","")
        if (lastOptions == options && lastSource == source) {
            cache?.let { if (now - refreshed in 0L..300L && now - it.getLong("time") <= 43200) return it }
            require(now - failed !in 0L..30L) { "签名索引暂不可用" }
        }
        val key = publicKey(context)
        val floor = prefs.getLong("index-time", 0)
        for (url in routes(context, options, URL_INDEX + "?slot=" + now / 300)) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val data = runCatching {
                verify(String(bytes(url, options, 2100000), Charsets.US_ASCII), key, now, floor)
            }.getOrNull() ?: continue
            prefs.edit().putLong("index-time",data.getLong("time")).apply()
            lastOptions = options
            lastSource = source
            cache = data
            refreshed = now
            failed = 0
            return data
        }
        cache = null
        lastOptions = options
        lastSource = source
        failed = now
        error("无法获取有效签名索引")
    }

    fun item(context: Context, options: NetworkOptions, repo: String): JSONObject =
        load(context, options).getJSONObject("items").getJSONObject(repo)

    fun release(context: Context, options: NetworkOptions, repo: String, preview: Boolean,
                selector: Regex?): JSONObject {
        val list = item(context, options, repo).getJSONArray(if (preview) "preview" else "stable")
        for (i in 0 until list.length()) {
            val release = list.getJSONObject(i)
            val assets = release.getJSONArray("assets")
            if ((0 until assets.length()).any { selector?.matches(assets.getJSONObject(it).getString("name")) != false })
                return release
        }
        error("签名清单无匹配版本")
    }

    fun readme(context: Context, options: NetworkOptions, repo: String): JSONObject {
        val doc = item(context, options, repo).getJSONObject("doc")
        val url = doc.getString("url")
        require(url.startsWith("https://raw.githubusercontent.com/$repo/", true))
        for (route in routes(context, options, url)) {
            val body = runCatching { bytes(route, options, 1048576) }.getOrNull() ?: continue
            val hash = MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) }
            if (hash == doc.getString("hash")) return JSONObject().put("path",doc.getString("path"))
                .put("download_url",url).put("content",Base64.getEncoder().encodeToString(body))
        }
        error("项目说明校验失败")
    }
}
