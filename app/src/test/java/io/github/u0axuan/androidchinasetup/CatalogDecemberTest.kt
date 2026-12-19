package io.github.u0axuan.androidchinasetup

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CatalogDecemberTest {
    @Test fun releasedVersionsMatchInstalledApks() {
        assertEquals("已是最新版", AppVersions("0.1.0-md3e",
            apkVersionForTag("xiaozhuhou233/qplayer-next", "v2026.11.02")).action)
        assertEquals("已是最新版", AppVersions("0.1.6.1",
            apkVersionForTag("iisu-network/iiSU", "0.0.7.5")).action)
        assertEquals("v2027.01.01", apkVersionForTag("xiaozhuhou233/qplayer-next", "v2027.01.01"))
    }

    @Test fun catalogSelectsCorrectVariants() {
        val apps = Catalog.parse(File("src/main/assets/apps.json").readText()).associateBy { it.name }
        assertFalse("FuoEvolve" in apps)
        assertFalse(apps.getValue("HelpRoot").canDownload)
        assertFalse(apps.getValue("SukiSU Nova").canDownload)
        assertEquals("dev.t1m3.qplayer.md3e", apps.getValue("QPlayer Next").packageName)
        val selector = Regex(apps.getValue("MD3Music").apkSelector)
        assertTrue(selector.matches("MD3Music-6.5.0-standard-arm64-v8a.apk"))
        assertFalse(selector.matches("MD3Music-6.5.0-tv-arm64-v8a.apk"))
        assertFalse(selector.matches("MD3Music-6.5.0-apple-music-arm64-v8a.apk"))
    }
}
