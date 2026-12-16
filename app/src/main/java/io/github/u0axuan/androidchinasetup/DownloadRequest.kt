package io.github.u0axuan.androidchinasetup

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class DownloadRequest(
    val repository: String,
    val catalogId: String,
    val title: String,
    val preferred: String,
    val updating: Boolean,
    val options: NetworkOptions,
    val sources: SourceSelection,
    val expectedPackage: String,
    val preview: Boolean,
    val verifiedTag: String,
    val id: String = java.util.UUID.randomUUID().toString()
)

internal class DownloadJournal(context: Context) {
    private val prefs = context.getSharedPreferences("active-download", Context.MODE_PRIVATE)
    val partial = File(context.cacheDir, "apk_downloads/pending.apk")
    val paused get() = prefs.getBoolean("paused", false)

    fun begin(requests: List<DownloadRequest>): Boolean =
        saveQueue(JSONArray().apply { requests.forEach { put(encode(it)) } })

    fun advance(): Boolean {
        val queue = queue() ?: return false
        queue.remove(0)
        return if (queue.length() == 0) clearRequest() else saveQueue(queue)
    }

    private fun saveQueue(queue: JSONArray): Boolean =
        prefs.edit().clear().putString("queue", queue.toString()).commit()

    private fun queue(): JSONArray? = prefs.getString("queue", null)?.let {
        runCatching { JSONArray(it) }.getOrNull()
    }

    private fun encode(request: DownloadRequest): JSONObject = JSONObject()
            .put("id", request.id)
            .put("repository", request.repository)
            .put("catalogId", request.catalogId)
            .put("title", request.title)
            .put("preferred", request.preferred)
            .put("updating", request.updating)
            .put("proxyEnabled", request.options.proxyEnabled)
            .put("proxyType", request.options.proxyType)
            .put("proxyHost", request.options.proxyHost)
            .put("proxyPort", request.options.proxyPort)
            .put("sourceId", request.sources.selectedId)
            .put("mirrors", DownloadSources.toJson(request.sources.customs))
            .put("expectedPackage", request.expectedPackage)
            .put("preview", request.preview)
            .put("verifiedTag", request.verifiedTag)

    fun request(): DownloadRequest? {
        val entry = queue()?.optJSONObject(0) ?: return null
        return runCatching { entry.decodeRequest() }.getOrNull()
    }

    private fun JSONObject.decodeRequest() =
        DownloadRequest(
            getString("repository"), getString("catalogId"), getString("title"),
            getString("preferred"), getBoolean("updating"),
            NetworkOptions(getBoolean("proxyEnabled"), getString("proxyType"),
                getString("proxyHost"), getInt("proxyPort")),
            SourceSelection(getString("sourceId"), DownloadSources.fromJson(getString("mirrors"))),
            getString("expectedPackage"), getBoolean("preview"), getString("verifiedTag"), getString("id")
        )

    fun asset(): ReleaseAsset? = read("asset") {
        ReleaseAsset(getString("url"), getString("name"), optString("sha256").ifBlank { null }, getLong("size"))
    }

    fun pin(asset: ReleaseAsset) {
        val entry = JSONObject().put("url", asset.url).put("name", asset.name)
            .put("sha256", asset.sha256.orEmpty()).put("size", asset.size)
        check(prefs.edit().putString("asset", entry.toString()).commit()) { "无法保存下载任务" }
    }

    fun setPaused(value: Boolean) = prefs.edit().putBoolean("paused", value).commit()

    // Clear the request first so the service cannot revive a cancelled task after process loss.
    fun clearRequest() = prefs.edit().clear().commit()

    fun discardPartial() {
        partial.delete()
        File(partial.parentFile, "pending.response").delete()
    }

    private fun <T> read(key: String, decode: JSONObject.() -> T): T? =
        prefs.getString(key, null)?.let { runCatching { JSONObject(it).decode() }.getOrNull() }
}
