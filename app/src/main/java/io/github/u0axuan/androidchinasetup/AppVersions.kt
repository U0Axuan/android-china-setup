package io.github.u0axuan.androidchinasetup

internal class AppVersions(private val installed: String?, private val latest: String) {
    private fun normalized(value: String) = value.trim().removePrefix("v").removePrefix("V")
    private fun numbers(value: String): List<Long>? {
        val text = normalized(value)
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
    val canInstall = installed == null || comparison == 1
    val description = listOfNotNull(
        latest.takeIf { it.isNotBlank() }?.let { "最新 $it" },
        installed?.let { if (it.isBlank()) "已安装" else "本机 $it" }
    ).joinToString(" · ")
}
