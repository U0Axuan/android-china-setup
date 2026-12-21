package io.github.u0axuan.androidchinasetup

import java.io.Reader

/** Keep the authors' UTF-8 text separate from the bounded Markdown preview. */
internal object ReadmeSource {
    const val LIMIT = 4 * 1024 * 1024

    fun read(reader: Reader, limit: Int = LIMIT): String {
        val buffer = CharArray(8192)
        val text = StringBuilder()
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) return text.toString()
            require(count <= limit - text.length) { "README 超过本地阅读上限" }
            text.append(buffer, 0, count)
        }
    }

    // Avoid oversized Compose text layouts. Never trim or split a surrogate pair or CRLF.
    fun blocks(text: String): List<String> = buildList {
        var start = 0
        while (start < text.length) {
            var end = minOf(start + 4096, text.length)
            if (end < text.length) {
                val line = (end - 1 downTo start + 2048).firstOrNull { text[it] == '\n' } ?: -1
                if (line >= start + 2048) end = line + 1
                if (text[end - 1].isHighSurrogate() || text[end - 1] == '\r') end--
            }
            add(text.substring(start, end))
            start = end
        }
    }
}
