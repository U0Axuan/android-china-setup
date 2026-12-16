package io.github.u0axuan.androidchinasetup

import org.json.JSONObject
import java.io.File

internal data class PartialResponse(val assetUrl: String, val sha256: String?, val sourceUrl: String, val etag: String?) {
    fun matches(asset: ReleaseAsset, source: String): Boolean =
        asset.url == assetUrl && asset.sha256 == sha256 && source == sourceUrl &&
            (etag != null || sha256 != null)

    fun write(file: File) {
        file.writeText(JSONObject().put("asset", assetUrl).put("sha256", sha256.orEmpty())
            .put("source", sourceUrl).put("etag", etag.orEmpty()).toString())
    }

    companion object {
        private val range = Regex("""bytes (\d+)-(\d+)/(\d+)""")

        fun read(file: File): PartialResponse? = runCatching {
            val entry = JSONObject(file.readText())
            PartialResponse(entry.getString("asset"), entry.getString("sha256").ifBlank { null },
                entry.getString("source"), strongTag(entry.getString("etag")))
        }.getOrNull()

        fun strongTag(value: String?): String? =
            value?.takeIf { it.length > 2 && it.first() == '"' && it.last() == '"' }

        fun acceptRange(header: String?, etag: String?, expectedTag: String?, start: Long, expectedSize: Long): Long? {
            if (expectedTag != null && etag != expectedTag) return null
            val fields = range.matchEntire(header.orEmpty())?.groupValues ?: return null
            val first = fields[1].toLongOrNull() ?: return null
            val last = fields[2].toLongOrNull() ?: return null
            val size = fields[3].toLongOrNull() ?: return null
            return size.takeIf { first == start && start in 1 until size && last == size - 1 &&
                (expectedSize <= 0 || expectedSize == size) }
        }
    }
}
