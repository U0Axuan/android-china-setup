package io.github.u0axuan.androidchinasetup

internal class AppVersions(private val installed: String?, private val latest: String, private val osu: Boolean = false) {
    private fun normalized(value: String) = value.trim().removePrefix("v").removePrefix("V")
    private fun numbers(value: String): List<Long>? {
        val text = if (osu) normalized(value).removeSuffix("-lazer").removeSuffix("-tachyon") else normalized(value)
        if (!text.matches(Regex("""\d+(\.\d+)*"""))) return null
        return text.split('.').map { it.toLongOrNull() ?: return null }
    }

    private val comparison: Int? = installed?.let { local ->
        if (latest.isBlank() || local.isBlank()) return@let null
        if (normalized(latest).equals(normalized(local), true)) return@let 0
        val a = numbers(latest) ?: return@let null
        val b = numbers(local) ?: return@let null
        (0 until maxOf(a.size, b.size)).map {
            a.getOrElse(it) { 0L }.compareTo(b.getOrElse(it) { 0L })
        }.firstOrNull { it != 0 } ?: 0
    }

    val action = when {
        installed == null -> "下载"
        comparison == null -> "已安装"
        comparison > 0 -> "更新"
        comparison == 0 -> "已是最新版"
        else -> "本机较新"
    }
    val majorUpdate = comparison == 1 && installed?.let { local ->
        val current = numbers(local)?.firstOrNull()
        val next = numbers(latest)?.firstOrNull()
        current != null && next != null && next > current
    } == true
    val canInstall = installed == null || comparison == 1
    val description get() = describe(false)

    fun describe(english: Boolean) = listOfNotNull(
        latest.takeIf { it.isNotBlank() }?.let { if (english) "Latest $it" else "最新 $it" },
        installed?.let { if (it.isBlank()) { if (english) "Installed" else "已安装" } else if (english) "Installed $it" else "本机 $it" }
    ).joinToString(" · ")
}

internal fun compactStars(count: Int): String {
    val unit = when {
        count >= 999_950 -> 1_000_000
        count >= 1_000 -> 1_000
        else -> return "⭐️$count"
    }
    val value = String.format(java.util.Locale.ROOT, "%.1f", count.toDouble() / unit).removeSuffix(".0")
    return "⭐️" + value + if (unit == 1_000) "K" else "M"
}

internal fun staleUpdate(code: Long, installedCode: Long?, version: String, latest: String): Boolean =
    (installedCode != null && code <= installedCode) ||
        (version.isNotBlank() && AppVersions(version, latest).canInstall)
