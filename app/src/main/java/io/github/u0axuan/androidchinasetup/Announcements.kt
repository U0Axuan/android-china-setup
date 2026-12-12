package io.github.u0axuan.androidchinasetup

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class Announcement(val id: String, val zh: String, val en: String) {
    fun message(english: Boolean) = if (english) en.ifBlank { zh } else zh.ifBlank { en }
}

internal object Announcements {
    private const val URL_PATH =
        "https://raw.githubusercontent.com/U0Axuan/android-china-setup/main/catalog/announcement.json"

    private fun parse(raw: String): Announcement? {
        val json = JSONObject(raw)
        if (!json.optBoolean("active")) return null
        val id = json.getString("id")
        val zh = json.optString("zh").trim()
        val en = json.optString("en").trim()
        require(id.length in 1..80 && (zh.isNotBlank() || en.isNotBlank()))
        require(listOf(zh, en).all { it.length <= 220 && it.none { char -> char == '\n' || char == '\r' } })
        return Announcement(id, zh, en)
    }

    fun cached(context: Context): Announcement? {
        val raw = context.getSharedPreferences("announcement", Context.MODE_PRIVATE).getString("json", null)
            ?: context.assets.open("announcement.json").bufferedReader().use { it.readText() }
        return runCatching { parse(raw) }.getOrNull()
    }

    fun refresh(context: Context): Announcement? = runCatching {
        val connection = URL(URL_PATH).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            require(connection.responseCode == 200)
            val raw = connection.inputStream.use { stream ->
                val bytes = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(1024)
                while (true) {
                    val n = stream.read(chunk)
                    if (n < 0) break
                    require(bytes.size() + n <= 4096)
                    bytes.write(chunk, 0, n)
                }
                bytes.toString("UTF-8")
            }
            val announcement = parse(raw)
            context.getSharedPreferences("announcement", Context.MODE_PRIVATE).edit().putString("json", raw).apply()
            announcement
        } finally { connection.disconnect() }
    }.getOrElse { cached(context) }
}
