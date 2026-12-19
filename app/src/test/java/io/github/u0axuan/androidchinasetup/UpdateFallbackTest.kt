package io.github.u0axuan.androidchinasetup

import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.*
import org.junit.Test

class UpdateFallbackTest {
    private class Response(url: URL, val status: Int, val location: String? = null) : HttpURLConnection(url) {
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getHeaderField(name: String) = if (name == "Location") location else null
        override fun getInputStream() = """{"tag_name":"v0.9.1","body":"notes"}""".byteInputStream()
    }

    @Test fun apiSuccessNeedsNoMirror() {
        val result = SelfUpdater.checkOfficial { url ->
            assertEquals("api.github.com", url.host)
            Response(url, 200)
        }
        assertFalse(result.usedReleasePage)
        assertEquals("notes", result.notes)
    }

    @Test fun blockedApiUsesOnlyOfficialRedirect() {
        for (code in listOf(403, 429, 503)) {
            val result = SelfUpdater.checkOfficial { url ->
                if (url.host == "api.github.com") Response(url, code)
                else {
                    assertEquals(SelfUpdater.RELEASE_URL, url.toString())
                    Response(url, 302, "/${SelfUpdater.REPOSITORY}/releases/tag/v0.9.2")
                }
            }
            assertEquals("v0.9.2", result.version)
            assertTrue(result.usedReleasePage)
        }
    }

    @Test fun rejectUnrelatedAndPreviewRedirects() {
        for (target in listOf("https://example.org/releases/tag/v8.8.8", "/other/app/releases/tag/v9.9",
            "${SelfUpdater.PROJECT_URL}/releases/tag/v2.0-beta")) {
            assertThrows(IllegalStateException::class.java) {
                SelfUpdater.checkOfficial { url ->
                    if (url.host == "api.github.com") Response(url, 403) else Response(url, 302, target)
                }
            }
        }
    }

    @Test fun speedTestRejectsHtmlAndShortBodies() {
        val sample = ByteArray(8192)
        assertFalse(isApkSample(sample, sample.size))
        byteArrayOf(80, 75, 3, 4).copyInto(sample)
        assertFalse(isApkSample(sample, 4))
        assertTrue(isApkSample(sample, sample.size))
    }
}
