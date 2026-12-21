package io.github.u0axuan.androidchinasetup

import java.net.URI
import org.commonmark.Extension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.Emphasis
import org.commonmark.node.Link
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser
import org.jsoup.Jsoup

/** A safe, readable representation of untrusted upstream Markdown, without a WebView. */
data class ReadmePart(
    val type: Type,
    val text: String = "",
    val depth: Int = 0,
    val spans: List<MarkdownSpan> = emptyList(),
    val rows: List<List<ReadmePart>> = emptyList()
) {
    enum class Type { HEADING, PARAGRAPH, BULLET, QUOTE, CODE, RULE, TABLE }
}

data class MarkdownSpan(val start: Int, val end: Int, val kind: Kind, val url: String? = null) {
    enum class Kind { BOLD, ITALIC, CODE, LINK }
}

object ReadmeDocument {
    private val extensions: List<Extension> = listOf(TablesExtension.create())
    private val parser = Parser.builder().extensions(extensions).build()

    internal fun resolveLink(destination: String, documentUrl: String?): String? {
        if (destination.startsWith("//")) return null
        val target = runCatching {
            val uri = URI(destination)
            if (uri.isAbsolute) uri else documentUrl?.let { URI(it).resolve(uri) }
        }.getOrNull() ?: return null
        return target.toASCIIString().takeIf {
            target.scheme.equals("https", ignoreCase = true) &&
                !target.host.isNullOrBlank() && target.userInfo == null
        }
    }

    fun plainText(raw: String): String = parse(raw).joinToString(" ") { it.text }

    private val forbiddenHtml =
        "script,style,iframe,object,embed,svg,img,picture,source,video,form,button,nav,canvas"

    private fun htmlText(raw: String): String {
        val doc = Jsoup.parseBodyFragment(raw)
        doc.select(forbiddenHtml).remove()
        return doc.body().text().replace(Regex("[ \t]{2,}"), " ").trim()
    }

    /** Preserve the meaning of authored HTML blocks without rendering active HTML. */
    private fun htmlParts(raw: String, add: (ReadmePart.Type, String, Int) -> Unit) {
        val doc = Jsoup.parseBodyFragment(raw)
        doc.select(forbiddenHtml).remove()
        fun walk(element: org.jsoup.nodes.Element, depth: Int = 0) {
            when (element.normalName()) {
                "h1", "h2", "h3", "h4", "h5", "h6" ->
                    add(ReadmePart.Type.HEADING, element.text(),
                        element.normalName().last().digitToIntOrNull() ?: 3)
                "p", "summary" -> add(ReadmePart.Type.PARAGRAPH, element.text(), depth)
                "pre" -> add(ReadmePart.Type.CODE, element.wholeText(), depth)
                "blockquote" -> add(ReadmePart.Type.QUOTE, element.text(), depth)
                "hr" -> add(ReadmePart.Type.RULE, "", depth)
                "table" -> element.select("tr").take(40).forEach { row ->
                    val cols = row.select("th,td").take(8).map { it.text().trim() }
                        .filter { it.isNotBlank() }
                    if (cols.isNotEmpty()) add(ReadmePart.Type.BULLET, cols.joinToString("  |  "), depth)
                }
                "ul", "ol" -> element.children().filter { it.normalName() == "li" }
                    .take(60).forEachIndexed { index, item ->
                        val marker = if (element.normalName() == "ol") (index + 1).toString() + ". "
                            else "• "
                        add(ReadmePart.Type.BULLET, marker + item.text(), depth + 1)
                    }
                "br" -> Unit
                else -> {
                    val children = element.children()
                    if (children.isEmpty()) {
                        add(ReadmePart.Type.PARAGRAPH, element.text(), depth)
                    } else if (element.normalName() in setOf(
                            "body", "div", "section", "article", "details")) {
                        val own = element.ownText().trim()
                        if (own.isNotBlank()) add(ReadmePart.Type.PARAGRAPH, own, depth)
                        children.forEach { walk(it, depth) }
                    } else add(ReadmePart.Type.PARAGRAPH, element.text(), depth)
                }
            }
        }
        walk(doc.body())
    }

    private fun inline(parent: Node, prefix: String, documentUrl: String?): ReadmePart {
        val output = StringBuilder(prefix)
        val spans = mutableListOf<MarkdownSpan>()
        fun walk(node: Node) {
            val start = output.length
            var url: String? = null
            val kind = when (node) {
                is StrongEmphasis -> MarkdownSpan.Kind.BOLD
                is Emphasis -> MarkdownSpan.Kind.ITALIC
                is Code -> MarkdownSpan.Kind.CODE
                is Link -> {
                    url = resolveLink(node.destination, documentUrl)
                    MarkdownSpan.Kind.LINK.takeIf { url != null }
                }
                else -> null
            }
            when (node) {
                is Text -> output.append(node.literal)
                is Code -> output.append(node.literal)
                is HtmlInline -> output.append(htmlText(node.literal))
                is Image -> Unit
                is HardLineBreak -> output.append('\n')
                is SoftLineBreak -> output.append(' ')
                else -> {
                    var child = node.firstChild
                    while (child != null) {
                        walk(child)
                        child = child.next
                    }
                }
            }
            if (kind != null && output.length > start) spans.add(MarkdownSpan(start, output.length, kind, url))
        }
        var child = parent.firstChild
        while (child != null) {
            walk(child)
            child = child.next
        }
        val text = output.toString().take(8000)
        return ReadmePart(ReadmePart.Type.PARAGRAPH, text,
            spans = spans.filter { it.start < text.length }.map { it.copy(end = minOf(it.end, text.length)) })
    }

    fun parse(raw: String, documentUrl: String? = null): List<ReadmePart> {
        if (raw.isBlank()) return emptyList()
        val result = ArrayList<ReadmePart>()
        fun add(type: ReadmePart.Type, text: String = "", depth: Int = 0) {
            if (result.size >= 180 || (text.isBlank() && type != ReadmePart.Type.RULE)) return
            result.add(ReadmePart(type, text.take(8000), depth))
        }
        fun addInline(type: ReadmePart.Type, node: Node, prefix: String = "", depth: Int = 0) {
            val part = inline(node, prefix, documentUrl)
            if (result.size < 180 && part.text.isNotBlank()) result.add(part.copy(type = type, depth = depth))
        }
        fun visit(node: Node, listPrefix: String = "", depth: Int = 0) {
            if (result.size >= 180) return
            when (node) {
                is Heading -> addInline(ReadmePart.Type.HEADING, node, depth = node.level)
                is Paragraph -> addInline(if (listPrefix.isNotBlank()) ReadmePart.Type.BULLET
                    else ReadmePart.Type.PARAGRAPH, node, listPrefix, depth)
                is TableBlock -> {
                    val rows = mutableListOf<List<ReadmePart>>()
                    var section = node.firstChild
                    while (section != null && rows.size < 40) {
                        var row = section.firstChild
                        while (row is TableRow && rows.size < 40) {
                            val cells = mutableListOf<ReadmePart>()
                            var cell = row.firstChild
                            while (cell != null && cells.size < 8) {
                                cells.add(inline(cell, "", documentUrl))
                                cell = cell.next
                            }
                            if (cells.isNotEmpty()) rows.add(cells)
                            row = row.next
                        }
                        section = section.next
                    }
                    result.add(ReadmePart(ReadmePart.Type.TABLE, rows = rows))
                }
                is HtmlBlock -> htmlParts(node.literal, ::add)
                is FencedCodeBlock -> add(ReadmePart.Type.CODE, node.literal.trimEnd())
                is IndentedCodeBlock -> add(ReadmePart.Type.CODE, node.literal.trimEnd())
                is BlockQuote -> {
                    var child = node.firstChild
                    while (child != null) {
                        if (child is Paragraph) addInline(ReadmePart.Type.QUOTE, child)
                        else visit(child, "", depth)
                        child = child.next
                    }
                }
                is BulletList, is OrderedList -> {
                    val numbered = node is OrderedList
                    var index = 1
                    var item = node.firstChild
                    while (item != null) {
                        if (item is ListItem) {
                            val prefix = if (numbered) index.toString() + ". " else "• "
                            var child = item.firstChild
                            while (child != null) {
                                if (child is Paragraph) visit(child, prefix, depth + 1)
                                else visit(child, "", depth + 1)
                                child = child.next
                            }
                        }
                        index++
                        item = item.next
                    }
                }
                is ThematicBreak -> add(ReadmePart.Type.RULE)
                else -> {
                    var child = node.firstChild
                    while (child != null) {
                        visit(child, listPrefix, depth)
                        child = child.next
                    }
                }
            }
        }
        return runCatching {
            var child = parser.parse(raw.take(48000)).firstChild
            while (child != null) {
                visit(child)
                child = child.next
            }
            result.toList()
        }.getOrElse { listOf(ReadmePart(ReadmePart.Type.PARAGRAPH,
            htmlText(raw.take(2000)))) }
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
        if (part.spans.any { it.kind == MarkdownSpan.Kind.CODE } || instructions.containsMatchIn(part.text))
            return@mapNotNull null
        part.copy(spans = part.spans.filterNot { it.kind == MarkdownSpan.Kind.LINK })
    }
}
