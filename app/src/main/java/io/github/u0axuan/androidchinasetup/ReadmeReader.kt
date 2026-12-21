package io.github.u0axuan.androidchinasetup

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal data class ReadmeIndex(val original: String, val paths: List<String>, val ref: String, val originalTag: String?)

internal class ReadmeReader(private val context: Context, private val repo: String) {
    private val prefs = context.getSharedPreferences("readme-languages-v1", Context.MODE_PRIVATE)
    private val key = "$repo/"
    private fun network(): NetworkOptions {
        val p = context.getSharedPreferences("preferences", Context.MODE_PRIVATE)
        return NetworkOptions(p.getBoolean("proxyEnabled",false), p.getString("proxyType","HTTP") ?: "HTTP",
            p.getString("proxyHost","").orEmpty().trim(), p.getString("proxyPort","")?.toIntOrNull() ?: 0)
    }
    private fun request(url: String, limit: Int): String {
        val conn = URL(url).openConnection(network().connectionProxy()) as HttpURLConnection
        try {
            conn.connectTimeout = 5000
            conn.readTimeout = 7000
            conn.setRequestProperty("User-Agent", "Android-China-Setup")
            require(conn.responseCode == 200)
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { ReadmeSource.read(it, limit) }
        } finally { conn.disconnect() }
    }

    fun choice(): String? = prefs.getString(key + ":choice", null)
    fun select(path: String) = prefs.edit().putString(key + ":choice", path).apply()

    fun cachedIndex(): ReadmeIndex? = runCatching {
        val data = JSONObject(prefs.getString(key + ":index", null) ?: return null)
        val paths = data.getJSONArray("paths")
        ReadmeIndex(data.getString("original"), List(paths.length()) { paths.getString(it) }, data.getString("ref"), data.optString("originalTag").ifBlank { null })
    }.getOrNull()

    fun discover(): ReadmeIndex {
        if (repo == "gitlab:fdroid/fdroidclient") return ReadmeIndex("README.md", listOf("README.md"), "master", null)
        val cached = cachedIndex()
        if (cached != null && System.currentTimeMillis() - prefs.getLong(key + ":time", 0) in 0L..86_400_000L) return cached
        require(repo.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")))
        val base = "https://api.github.com/repos/$repo"
        val entry = officialLookup(api = { JSONObject(request("$base/readme", 2_000_000)) },
            web = { SignedIndex.readme(context, network(), repo) })
        val original = entry.getString("path")
        val raw = entry.getString("download_url")
        val prefix = "https://raw.githubusercontent.com/$repo/"
        require(raw.startsWith(prefix, ignoreCase = true))
        val location = Uri.decode(raw.substring(prefix.length))
        require(location.endsWith("/$original"))
        val ref = location.removeSuffix("/$original")
        require(ref.isNotBlank() && !ref.contains(".."))
        val body = if (entry.optString("content").isNotBlank()) {
            String(Base64.decode(entry.getString("content"), Base64.DEFAULT), Charsets.UTF_8)
        } else request(raw, ReadmeSource.LIMIT)
        if (body.isNotBlank()) save(original, body)
        val paths = linkedSetOf(original)
        paths.addAll(ReadmeLanguages.linkedPaths(repo, ref, original, body))
        val directory = Uri.encode(original.substringBeforeLast('/', ""), "/")
        val listing = runCatching {
            JSONArray(request("$base/contents/$directory?ref=${Uri.encode(ref)}", 1_000_000))
        }.getOrNull()
        for (i in 0 until (listing?.length() ?: 0)) {
            val item = listing!!.getJSONObject(i)
            val path = item.optString("path")
            if (item.optString("type") == "file" && ReadmeLanguages.tag(path) != null) paths.add(path)
        }
        val index = ReadmeIndex(original, paths.toList(), ref, ReadmeLanguages.originalTag(body))
        prefs.edit().putString(key + ":index", JSONObject().put("original", original)
            .put("originalTag", index.originalTag).put("ref", ref).put("paths", JSONArray(index.paths)).toString())
            .putLong(key + ":time", if (listing == null) 0L else System.currentTimeMillis()).apply()
        return index
    }

    fun cached(path: String): String {
        val value = prefs.getString(key + path, "").orEmpty()
        // A legacy cache at exactly the old cutoff cannot prove completeness.
        return if (value.length == 48000 && !prefs.getBoolean(key + path + ":whole", false)) "" else value
    }
    private fun save(path: String, body: String) {
        prefs.edit().putString(key + path, body).putBoolean(key + path + ":whole", true).putLong(key + path + ":time", System.currentTimeMillis()).apply()
    }
    fun read(index: ReadmeIndex, path: String): String {
        require(path in index.paths)
        val cached = cached(path)
        if (cached.isNotBlank() && System.currentTimeMillis() - prefs.getLong(key + path + ":time", 0) in 0L..86_400_000L) return cached
        if (repo == "gitlab:fdroid/fdroidclient") {
            return request("https://gitlab.com/fdroid/fdroidclient/-/raw/master/README.md", ReadmeSource.LIMIT)
                .also { require(it.isNotBlank() && !it.trimStart().startsWith("<!doctype html", true)); save(path, it) }
        }
        return request("https://raw.githubusercontent.com/$repo/${Uri.encode(index.ref, "/")}/${Uri.encode(path, "/")}", ReadmeSource.LIMIT)
            .also { require(it.isNotBlank()); save(path, it) }
    }
}
