package io.github.u0axuan.androidchinasetup

import android.content.Context
import android.content.pm.PackageManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val version: String, val pageUrl: String, val notes: String, val usedReleasePage: Boolean = false, val indexed: Boolean = false)

/** Release checks run on worker threads; installation always requires consent. */
object SelfUpdater {
    const val REPOSITORY = "U0Axuan/android-china-setup"
    const val PROJECT_URL = "https://github.com/U0Axuan/android-china-setup"
    const val RELEASE_URL = "https://github.com/U0Axuan/android-china-setup/releases/latest"

    fun isNewer(remote: String, installed: String): Boolean {
        fun parts(s: String): List<Int> =
            s.removePrefix("v").substringBefore('-').split('.')
                .map { it.toIntOrNull() ?: 0 }
        val r = parts(remote)
        val l = parts(installed)
        for (i in 0 until maxOf(r.size, l.size, 3)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return installed.contains("-") && !remote.contains("-")
    }

    fun check(network: NetworkOptions, context: Context): UpdateInfo {
        val proxy = network.connectionProxy()
        return checkOfficial(backup = {
            val tag = SignedIndex.release(context, network, REPOSITORY, false, null).getString("tag_name")
            require(releaseTag.matches(tag))
            UpdateInfo(tag, RELEASE_URL, "", indexed = true)
        }) { address ->
            (address.openConnection(proxy) as HttpURLConnection).apply {
                connectTimeout = 6500
                readTimeout = 8000
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("User-Agent", "Android-China-Setup-Updater")
            }
        }
    }

    private val releaseTag = Regex("""v\d{1,9}(?:\.\d{1,9}){1,3}""")

    internal fun checkOfficial(backup: (() -> UpdateInfo)? = null, open: (URL) -> HttpURLConnection): UpdateInfo {
        return officialLookup(backup = backup, api = {
            val conn = open(URL("https://api.github.com/repos/$REPOSITORY/releases/latest"))
            try {
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                require(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val tag = json.getString("tag_name")
                require(releaseTag.matches(tag) && !json.optBoolean("draft") && !json.optBoolean("prerelease"))
                UpdateInfo(tag, RELEASE_URL, json.optString("body").take(600))
            } finally { conn.disconnect() }
        }, web = {
            val latest = URL(RELEASE_URL)
            val conn = open(latest)
            try {
                conn.setRequestProperty("Accept", "text/html")
                require(conn.responseCode in setOf(301, 302, 303, 307, 308)) { "HTTP ${conn.responseCode}" }
                val target = URL(latest, requireNotNull(conn.getHeaderField("Location"))).toString()
                val prefix = "$PROJECT_URL/releases/tag/"
                val tag = target.removePrefix(prefix)
                require(target.startsWith(prefix) && releaseTag.matches(tag)) { "发布链接无效" }
                UpdateInfo(tag, RELEASE_URL, "", usedReleasePage = true)
            } finally { conn.disconnect() }
        })
    }

    /**
     * In-place upgrades need a matching signing identity. CI-generated debug
     * keys are not persistent across builds; stable release signing is required.
     */
    @Suppress("DEPRECATION")
    fun matchingSigner(context: Context, file: java.io.File): Boolean {
        val pm = context.packageManager
        val current = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val candidate = pm.getPackageArchiveInfo(
            file.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES
        ) ?: return false
        if (candidate.packageName != context.packageName) return false
        fun certs(info: android.content.pm.PackageInfo): Set<String> {
            val signing = info.signingInfo ?: return emptySet()
            val signatures = if (signing.hasMultipleSigners()) signing.apkContentsSigners
                             else signing.signingCertificateHistory
            return signatures.map {
                val hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(it.toByteArray())
                hash.joinToString("") { b -> "%02x".format(b) }
            }.toSet()
        }
        return certs(current).isNotEmpty() && certs(current) == certs(candidate)
    }
}
