package io.github.u0axuan.androidchinasetup

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CatalogDecemberTest {
    @Test fun releasedVersionsMatchInstalledApks() {
        assertEquals("已是最新版", AppVersions("3.3.0",
            apkVersionForTag("TIMER-err/qplayer", "v3.3.0")).action)
        assertEquals("已是最新版", AppVersions("0.1.6.1",
            apkVersionForTag("iisu-network/iiSU", "0.0.7.5")).action)
        assertEquals("v2027.01.01", apkVersionForTag("TIMER-err/qplayer", "v2027.01.01"))
    }

    @Test fun statsDoNotGrantDownloadAccess() {
        val apps = Catalog.parse(File("src/main/assets/apps.json").readText())
        val external = apps.filter { it.externalOnly }.associateBy { it.name }
        val sources = mapOf("GhostLock" to "LSPosed/LSPrivilege", "HelpRoot" to "80290457/helproot",
            "DirtyFrag" to "mitschud/DirtyFrag", "KSuRoot" to "hmascs/KSuRoot",
            "SukiSU Nova" to "SukiSU-Nova/SukiSU-Nova", "F-Droid" to "gitlab:fdroid/fdroidclient")
        for ((name, source) in sources) {
            val app = external.getValue(name)
            assertEquals(source, app.statsSource)
            if (!source.startsWith("gitlab:")) assertEquals(source, app.readmeRepository)
            assertFalse(app.canDownload)
            assertEquals(listOf(app), refreshTargets(listOf(app), emptySet(), setOf(app.catalogId)))
        }
        assertTrue(external.getValue("Via 浏览器").statsSource.isBlank())
        assertEquals(sources.size, sources.keys.map { external.getValue(it).catalogId }.toSet().size)
        assertEquals("⭐️0", compactStars(0))
    }

    @Test fun catalogSelectsCorrectVariants() {
        val apps = Catalog.parse(File("src/main/assets/apps.json").readText()).associateBy { it.name }
        assertFalse("FuoEvolve" in apps)
        val info = apps.getValue("HelpRoot")
        assertFalse(info.canDownload)
        assertTrue(info.metadataOnly)
        assertTrue(info.copy(name = "Example").metadataOnly)
        assertTrue(info.readmeSnapshot.contains("80290457/helproot"))
        assertTrue(info.packageName.isBlank() && info.repository.isBlank())
        assertFalse(info.copy(downloadMode = "auto", repository = "test/example").canDownload)
        assertFalse(apps.getValue("SukiSU Nova").canDownload)
        assertFalse("QPlayer Next" in apps)
        val qplayer = apps.getValue("QPlayer")
        assertEquals("TIMER-err/qplayer", qplayer.repository)
        assertEquals("dev.t1m3.qplayer", qplayer.packageName)
        assertEquals("https://github.com/TIMER-err/qplayer", qplayer.homepage)
        val qSelector = Regex(qplayer.apkSelector)
        assertTrue(qSelector.matches("QPlayer-3.3.0-android-universal.apk"))
        assertFalse(qSelector.matches("QPlayer-Dynamic-Cover-Mask-release.apk"))
        val selector = Regex(apps.getValue("MD3Music").apkSelector)
        assertTrue(selector.matches("MD3Music-6.5.0-standard-arm64-v8a.apk"))
        assertFalse(selector.matches("MD3Music-6.5.0-tv-arm64-v8a.apk"))
        assertFalse(selector.matches("MD3Music-6.5.0-apple-music-arm64-v8a.apk"))
    }

    @Test fun originalOverviewIsNotSkippedForExternalEntries() {
        val text = "# Example\n\nProject overview.\n\n## Usage\n\nInstructions\n\n## Credits and license\n\nAuthor"
        assertEquals(listOf("Example", "Project overview.", "Credits and license", "Author"),
            projectOverview(ReadmeDocument.parse(text, null)).map { it.text })
    }
}
