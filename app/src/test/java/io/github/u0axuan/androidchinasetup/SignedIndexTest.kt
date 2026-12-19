package io.github.u0axuan.androidchinasetup

import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class SignedIndexTest {
    @Test fun acceptsOnlyRecentAuthenticatedIndex() {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val raw = """{"time":100000,"items":{}}"""
        val payload = "ACS-index-v1:" + Base64.getEncoder().encodeToString(raw.toByteArray())
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(keys.private)
        signer.update(payload.toByteArray())
        val text = payload + "." + Base64.getEncoder().encodeToString(signer.sign())
        assertEquals(100000L, SignedIndex.verify(text,keys.public,100010,0).getLong("time"))
        assertTrue(runCatching { SignedIndex.verify(text.replace("v1:", "v1:A"),keys.public,100010,0) }.isFailure)
        assertTrue(runCatching { SignedIndex.verify(text,keys.public,150000,0) }.isFailure)
        assertTrue(runCatching { SignedIndex.verify(text,keys.public,100010,100001) }.isFailure)
    }

    @Test fun backupSurvivesBothFailures() {
        assertEquals("index", officialLookup(api = { error("403") }, web = { error("timeout") },
            backup = { "index" }))
    }

    @Test fun selectedAndDirectRoutes() {
        val url = "https://raw.githubusercontent.com/example/repo/main/index.txt"
        val choice = DownloadSources.presets.first()
        assertEquals(listOf(choice.prefix + "/" + url, url),
            DownloadSources.verifiedRoutes(url, SourceSelection(choice.id)).map { it.url })
        assertEquals(listOf(url), DownloadSources.verifiedRoutes(url, SourceSelection("official")).map { it.url })
    }

    @Test fun rawFallbacksSurviveUnusableApkMirrors() {
        val choices = listOf("a","b","c","ednovas","ghproxy-org","official").map { SourceChoice(it,it,it) }
        assertEquals(listOf("a","b","c","ghproxy-org","ednovas","official"),
            SignedIndex.orderedUrls(choices, choices, "official"))
        assertEquals("ghproxy-org", SignedIndex.orderedUrls(choices, null, "official").first())
        assertEquals(listOf("official"), SignedIndex.orderedUrls(choices.takeLast(1),null,"official"))
    }
}
