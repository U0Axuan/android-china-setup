package io.github.u0axuan.androidchinasetup

import org.commonmark.ext.gfm.tables.TablesExtension
import java.net.URI
import org.commonmark.Extension
import org.commonmark.parser.Parser
import org.jsoup.Jsoup
import org.commonmark.renderer.html.HtmlRenderer
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

/** A safe, readable representation of untrusted upstream Markdown, without a WebView. */
data class ReadmePart(
    val type: Type,
    val text: String = "",
    val depth: Int = 0,
    val spans: List<MarkdownSpan> = emptyList(),
    val images: List<ReadmeImage> = emptyList(),
    val rows: List<List<ReadmePart>> = emptyList()
) {
    enum class Type { HEADING, PARAGRAPH, BULLET, QUOTE, CODE, RULE, TABLE }
}

data class ReadmeImage(val url: String, val alt: String, val href: String?) {
    val isBadge = url.startsWith("https://img.shields.io/") ||
        (url.startsWith("https://raw.githubusercontent.com/") &&
            url.substringBefore('?').contains("/badges/", ignoreCase = true))
}

data class MarkdownSpan(val start: Int, val end: Int, val kind: Kind, val url: String? = null) {
    enum class Kind { BOLD, ITALIC, CODE, LINK, STRIKE }
}

object ReadmeDocument {
    private val extensions: List<Extension> = listOf(TablesExtension.create(), StrikethroughExtension.create())
    private val renderer = HtmlRenderer.builder().extensions(extensions).build()
    private val parser = Parser.builder().extensions(extensions).build()

    internal fun resolveLink(destination: String, documentUrl: String?): String? {
        if (destination.startsWith("//")) return null
        val target = runCatching {
            val uri = URI(destination.replace(" ", "%20"))
            if (uri.isAbsolute) uri else documentUrl?.let { URI(it).resolve(uri) }
        }.getOrNull() ?: return null
        return target.toASCIIString().takeIf {
            target.scheme.equals("https", ignoreCase = true) &&
                !target.host.isNullOrBlank() && target.userInfo == null
        }
    }

    fun plainText(raw: String): String = parse(raw).joinToString(" ") { it.text }

    // Parse inert HTML locally. No WebView, scripts or arbitrary remote image hosts.
    private fun imageUrl(src: String, base: String?): String? {
        if (src.isBlank()) return null
        val url = resolveLink(src, base) ?: return null
        val uri = URI(url)
        if (uri.port !in listOf(-1, 443)) return null
        return when (uri.host) {
            "github.com" -> url.replaceFirst(Regex("^https://github.com/([^/]+/[^/]+)/blob/"),
                "https://raw.githubusercontent.com/$1/").takeIf { it.startsWith("https://raw.githubusercontent.com/") }
            "gitlab.com" -> url.replace("/-/blob/", "/-/raw/").takeIf { "/-/raw/" in it }
            "raw.githubusercontent.com", "user-images.githubusercontent.com", "img.shields.io" -> url
            else -> null
        }
    }

    private fun inline(element: Element, prefix: String, base: String?): ReadmePart {
        val out = StringBuilder(prefix)
        val spans = mutableListOf<MarkdownSpan>()
        val images = mutableListOf<ReadmeImage>()
        fun walk(node: org.jsoup.nodes.Node, link: String? = null) {
            if (node is TextNode) {
                val str = if (node.parent()?.nodeName() == "code") node.wholeText else node.text()
                out.append(if (out.isEmpty() || out.last().isWhitespace()) str.trimStart() else str)
                return
            }
            if (node !is Element) return
            val start = out.length
            val tag = node.normalName()
            val href = if (tag == "a") resolveLink(node.attr("href"), base) else link
            when (tag) {
                "br" -> out.append('\n')
                "img" -> {
                    val alt = node.attr("alt")
                    val url = imageUrl(node.attr("src"), base)
                    if (url != null) images.add(ReadmeImage(url, alt, href)) else out.append(alt)
                }
                else -> node.childNodes().forEach { walk(it, href) }
            }
            val kind = when (tag) {
                "strong", "b" -> MarkdownSpan.Kind.BOLD
                "em", "i" -> MarkdownSpan.Kind.ITALIC
                "s", "del", "strike" -> MarkdownSpan.Kind.STRIKE
                "code", "kbd" -> MarkdownSpan.Kind.CODE
                "a" -> MarkdownSpan.Kind.LINK.takeIf { href != null }
                else -> null
            }
            if (kind != null && out.length > start) spans.add(MarkdownSpan(start, out.length, kind, href))
        }
        walk(element)
        return ReadmePart(ReadmePart.Type.PARAGRAPH, out.toString(), spans = spans, images = images)
    }

    fun parse(raw: String, documentUrl: String? = null): List<ReadmePart> {
        if (raw.isBlank()) return emptyList()
        val result = ArrayList<ReadmePart>()
        fun emit(part: ReadmePart) {
            if (part.text.isBlank() && part.images.isEmpty() && part.type != ReadmePart.Type.RULE) return
            if (part.text.length <= 8000) { result.add(part); return }
            var offset = 0
            for (chunk in ReadmeSource.blocks(part.text)) {
                val end = offset + chunk.length
                val spans = part.spans.filter { it.start < end && it.end > offset }.map {
                    it.copy(start = maxOf(0, it.start - offset), end = minOf(end, it.end) - offset)
                }
                result.add(part.copy(text = chunk, spans = spans,
                    images = if (offset == 0) part.images else emptyList()))
                offset = end
            }
        }
        fun visit(el: Element, depth: Int = 0, quoted: Boolean = false) {
            val tag = el.normalName()
            when (tag) {
                "h1","h2","h3","h4","h5","h6" -> emit(inline(el, "", documentUrl)
                    .copy(type = ReadmePart.Type.HEADING, depth = tag.last().digitToInt()))
                "hr" -> emit(ReadmePart(ReadmePart.Type.RULE))
                "pre" -> emit(ReadmePart(ReadmePart.Type.CODE, el.wholeText().removeSuffix("\n")))
                "ul","ol" -> {
                    val start = el.attr("start").toIntOrNull() ?: 1
                    el.children().filter { it.normalName() == "li" }.forEachIndexed { index, li ->
                        var prefix = if (tag == "ol") (start + index).toString() + ". " else "• "
                        val group = Element("span")
                        fun flush() {
                            if (group.childNodeSize() == 0) return
                            val item = inline(group, "", documentUrl)
                            if (item.text.isNotBlank() || item.images.isNotEmpty()) {
                                emit(inline(group, prefix, documentUrl).copy(type = ReadmePart.Type.BULLET, depth = depth + 1))
                                prefix = ""
                            }
                            group.empty()
                        }
                        for (child in li.childNodes().toList()) {
                            if (child is Element && child.normalName() in setOf("ul","ol","pre","blockquote","table")) {
                                flush()
                                visit(child, depth + 1, quoted)
                            } else {
                                if (child.nodeName() == "p") flush()
                                group.appendChild(child)
                            }
                        }
                        flush()
                    }
                }
                "table" -> {
                    val rows = el.select("tr").map { row ->
                        row.children().filter { it.normalName() in setOf("td","th") }.map { inline(it, "", documentUrl) }
                    }.filter { it.isNotEmpty() }
                    if (rows.isNotEmpty()) result.add(ReadmePart(ReadmePart.Type.TABLE,
                        rows.joinToString("\n") { cells -> cells.joinToString("  |  ") { it.text } }, rows = rows))
                }
                "body","section","article","div","details","blockquote","center" -> {
                    for (child in el.childNodes()) {
                        if (child is Element) visit(child, depth, quoted || tag == "blockquote")
                        else if (child is TextNode && !child.isBlank) emit(ReadmePart(
                            if (quoted || tag == "blockquote") ReadmePart.Type.QUOTE else ReadmePart.Type.PARAGRAPH, child.text()))
                    }
                }
                else -> emit(inline(el, "", documentUrl).copy(type =
                    if (quoted) ReadmePart.Type.QUOTE else ReadmePart.Type.PARAGRAPH))
            }
        }
        return runCatching {
            val doc = Jsoup.parseBodyFragment(renderer.render(parser.parse(raw)))
            doc.select("script,style,iframe,object,embed,svg,source,video,form,button,nav,canvas").remove()
            visit(doc.body())
            result.toList()
        }.getOrElse { ReadmeSource.blocks(raw).map { ReadmePart(ReadmePart.Type.CODE, it) } }
    }
}

/** Keep non-operational excerpts in source order without active links or command blocks. */
internal fun projectOverview(parts: List<ReadmePart>): List<ReadmePart> {
    val section = Regex("overview|about|introduction|credits|licen[cs]e|disclaimer|acknowledg|简介|概述|声明|致谢|许可|版权|风险提示", RegexOption.IGNORE_CASE)
    val instructions = Regex("https?://|adb |shell |payload|exploit|download|click |install |run |execute |下载|执行|运行|点击|命令|步骤|操作方法|教程|载荷|安装|刷入", RegexOption.IGNORE_CASE)
    var visible = true
    var headingSeen = false
    return parts.mapNotNull { part ->
        if (part.type == ReadmePart.Type.HEADING) {
            visible = (!headingSeen && part.depth == 1) || section.containsMatchIn(part.text)
            headingSeen = true
        }
        if (!visible || part.type !in setOf(ReadmePart.Type.HEADING, ReadmePart.Type.PARAGRAPH,
                ReadmePart.Type.QUOTE, ReadmePart.Type.BULLET)) return@mapNotNull null
        if (part.text.isBlank() || part.spans.any { it.kind == MarkdownSpan.Kind.CODE } || instructions.containsMatchIn(part.text))
            return@mapNotNull null
        part.copy(images = emptyList(), spans = part.spans.filterNot { it.kind == MarkdownSpan.Kind.LINK })
    }
}
