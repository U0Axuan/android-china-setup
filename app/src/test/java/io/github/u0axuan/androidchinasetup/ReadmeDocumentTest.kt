package io.github.u0axuan.androidchinasetup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadmeDocumentTest {
    @Test fun htmlAndBadgesAreNotShownAsRawMarkup() {
        val source = """
            <div align="center">
              <img src="https://img.shields.io/badge/test-blue" alt="Build">
              <h1>Sample App</h1>
              <p>A readable <b>description</b>.</p>
            </div>

            ## Features
            - NFC automation
            - Local-first

            [![Status](https://img.shields.io/badge/status-blue)](https://example.com)
        """.trimIndent()
        val parts = ReadmeDocument.parse(source)
        val text = parts.joinToString("\n") { it.text }
        assertTrue(text.contains("Sample App"))
        assertTrue(text.contains("Features"))
        assertTrue(text.contains("NFC automation"))
        assertFalse(text.contains("<img"))
        assertFalse(text.contains("<div"))
        assertFalse(text.contains("img.shields.io"))
        assertFalse(text.contains("badge/status"))
    }

    @Test fun codeAndListsRetainTheirStructure() {
        val source = "# Project\n\n1. First\n2. Second\n\n~~~bash\necho hi\n~~~\n"
        val parts = ReadmeDocument.parse(source)
        assertEquals(ReadmePart.Type.HEADING, parts.first().type)
        assertTrue(parts.any { it.type == ReadmePart.Type.BULLET && it.text == "1. First" })
        assertTrue(parts.any { it.type == ReadmePart.Type.CODE && it.text == "echo hi" })
    }

    @Test fun dangerousHtmlIsNeverRendered() {
        val parts = ReadmeDocument.parse("<script>alert('x')</script>\n\nHello")
        assertFalse(parts.joinToString("") { it.text }.contains("alert("))
        assertTrue(parts.any { it.text == "Hello" })
    }

    @Test fun htmlTablesAndDetailsAreReadableWithoutTags() {
        val text = """
            <details><summary>Install instructions</summary>
              <p>Use the original release.</p>
              <table><tr><th>Platform</th><th>Package</th></tr>
              <tr><td>Android</td><td>APK</td></tr></table>
              <pre>adb install app.apk</pre>
            </details>
        """.trimIndent()
        val parts = ReadmeDocument.parse(text)
        val readable = parts.joinToString("\n") { it.text }
        assertTrue(readable.contains("Install instructions"))
        assertTrue(readable.contains("Android  |  APK"))
        assertTrue(parts.any { it.type == ReadmePart.Type.CODE && it.text.contains("adb install") })
        assertFalse(readable.contains("<details"))
        assertFalse(readable.contains("<table"))
    }

    @Test fun standaloneHtmlLinksAndSpansKeepTheirText() {
        val parts = ReadmeDocument.parse("<div><a href=\"https://example.com\">Install</a><span>Settings</span></div>")
        assertTrue(parts.any { it.text == "Install" })
        assertTrue(parts.any { it.text == "Settings" })
    }

    @Test fun onlySafeRasterIconPathsAreAccepted() {
        assertTrue(Catalog.validLogoPath("app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp"))
        assertTrue(Catalog.validLogoPath(""))
        assertFalse(Catalog.validLogoPath("screenshot/logo.png"))
        assertFalse(Catalog.validLogoPath("docs/images/app-icon-512.png"))
        assertFalse(Catalog.validLogoPath("assets/graphics/icon_small.png"))
        assertFalse(Catalog.validLogoPath("../bad.png"))
        assertFalse(Catalog.validLogoPath("https://img.shields.io/badge.svg"))
        assertFalse(Catalog.validLogoPath("docs/images/brand.svg"))
        assertFalse(Catalog.validLogoPath("docs/../screenshots/test.png"))
    }

    @Test fun formattedInlineTextAndSafeLinksSurviveParsing() {
        val part = ReadmeDocument.parse(
            "1. **Bold** *italic* `code` [Guide](guide.md) [Blocked](javascript:alert(1))",
            "https://github.com/owner/app/blob/main/docs/README.md"
        ).single()
        assertEquals("1. Bold italic code Guide Blocked", part.text)
        assertEquals("Bold", part.spans.single { it.kind == MarkdownSpan.Kind.BOLD }.let {
            part.text.substring(it.start, it.end)
        })
        assertTrue(part.spans.any { it.kind == MarkdownSpan.Kind.ITALIC })
        assertTrue(part.spans.any { it.kind == MarkdownSpan.Kind.CODE })
        assertEquals("https://github.com/owner/app/blob/main/docs/guide.md",
            part.spans.single { it.kind == MarkdownSpan.Kind.LINK }.url)
        assertEquals(null, ReadmeDocument.resolveLink("//example.com/doc", "https://example.org/"))
        assertEquals(null, ReadmeDocument.resolveLink("https://name@example.com/doc", null))
    }

    @Test fun markdownTablesAndPlainSummariesRenderWithoutMarkup() {
        val table = ReadmeDocument.parse("| Item | State |\n| --- | --- |\n| APK | **Ready** |").single()
        assertEquals(ReadmePart.Type.TABLE, table.type)
        assertEquals(listOf("APK", "Ready"), table.rows[1].map { it.text })
        assertEquals("A clean summary", ReadmeDocument.plainText("A **clean** summary"))
    }

    @Test fun mixedHtmlAndMarkdownRetainLinksAndScreenshots() {
        val parts = ReadmeDocument.parse("""
            <p><a href="guide.md">Guide</a><br><b>Title</b></p>

            | ~~Old~~ | New |
            | --- | --- |
            | <img src="assets/start.jpg" alt="Start"> | ![Demo](demo.png) |
        """.trimIndent(), "https://github.com/example/app/blob/main/README.md")
        assertEquals("Guide\nTitle", parts.first().text)
        assertEquals("https://github.com/example/app/blob/main/guide.md", parts.first().spans.first().url)
        val rows = parts.last().rows
        assertEquals(MarkdownSpan.Kind.STRIKE, rows[0][0].spans.single().kind)
        assertEquals("https://raw.githubusercontent.com/example/app/main/assets/start.jpg",
            rows[1][0].images.single().url)
        assertEquals("Demo", rows[1][1].images.single().alt)
    }

    @Test fun longPreviewRetainsLastRowsParagraphsAndStyles() {
        val source = "a\n\n".repeat(220) + "**" + "x".repeat(50000) + "**\n\n" +
            "|Title|\n|---|\n" + "|cell|\n".repeat(50) + "|End|"
        val parts = ReadmeDocument.parse(source)
        assertEquals(50000, parts.flatMap { it.spans }.sumOf { it.end - it.start })
        assertEquals("End", parts.last().rows.last().single().text)
    }

    @Test fun unsafeImagesRemainTextOnly() {
        val doc = ReadmeDocument.parse("![local](http://localhost/a) ![invalid](file:///a)")
        assertTrue(doc.single().images.isEmpty())
        assertEquals("local invalid", doc.single().text)
    }

    @Test fun ximeBadgesStayCompactAndKeepLinksWithoutShrinkingScreenshots() {
        val parts = ReadmeDocument.parse("""
            <p align="center">
              <a href="releases"><img alt="Release" src="https://img.shields.io/github/v/release/example/app"></a>
              <img alt="Build" src="https://img.shields.io/badge/build-passing-green">
            </p>

            ![License](https://img.shields.io/badge/license-MIT-blue)
            ![Screen](assets/start.jpg)
        """.trimIndent(), "https://github.com/example/app/blob/main/README.md")
        val images = parts.flatMap { it.images }
        assertEquals(listOf(true, true, true, false), images.map { it.isBadge })
        assertEquals("https://github.com/example/app/blob/main/releases", images.first().href)
        assertEquals("Build", images[1].alt)
    }
}
