package io.github.u0axuan.androidchinasetup

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.net.Proxy
import org.junit.Assert.*
import org.junit.Test

class OfficialLookupTest {
    @Test fun slowApiDoesNotBlockOtherSource() {
        val latch = CountDownLatch(1)
        try {
            assertEquals("web", officialLookup(
                api = { latch.await(5, TimeUnit.SECONDS); "late" },
                web = { "web" }, delayMs = 10))
        } finally { latch.countDown() }
    }

    @Test fun unusableWebAssetDoesNotHideValidApiVariant() {
        val latch = CountDownLatch(1)
        assertEquals("android", officialLookup(
            api = { check(latch.await(3, TimeUnit.SECONDS)); "android" },
            web = { latch.countDown(); error("TV only") }, delayMs = 10))
    }

    @Test fun sameProxyForStoreAndUpdater() {
        assertEquals(Proxy.NO_PROXY, NetworkOptions().connectionProxy())
        assertEquals(Proxy.Type.SOCKS, NetworkOptions(true, "SOCKS5", "127.0.0.1", 1080).connectionProxy().type())
        assertThrows(IllegalArgumentException::class.java) { NetworkOptions(true).connectionProxy() }
    }

    @Test fun storeAndSelfUpdateCanSelectEveryPreset() {
        for (repo in listOf(SelfUpdater.REPOSITORY, "TIMER-err/qplayer")) {
            val url = "https://github.com/$repo/releases/download/v1.0/test.apk"
            val asset = ReleaseAsset(url, "test.apk", "a".repeat(64))
            for (source in DownloadSources.presets) {
                val choices = DownloadSources.candidates(asset, SourceSelection(source.id))
                assertEquals(listOf(source.prefix + "/" + url, url), choices.map { it.url })
            }
        }
    }
}
