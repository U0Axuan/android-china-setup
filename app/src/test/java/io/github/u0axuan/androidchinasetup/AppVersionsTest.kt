package io.github.u0axuan.androidchinasetup

import org.junit.Assert.*
import org.junit.Test

class AppVersionsTest {
    @Test fun stalePackagesCannotMasqueradeAsUpdates() {
        assertTrue(staleUpdate(20, 20L, "0.7.9", "v0.8.0"))
        assertTrue(staleUpdate(20, 19L, "0.7.9", "v0.8.0"))
        assertTrue(staleUpdate(26, 26L, "0.8.0", ""))
        assertTrue(staleUpdate(20, 26L, "0.7.9", ""))
        assertFalse(staleUpdate(26, 20L, "0.8.0", "v0.8.0"))
        assertFalse(staleUpdate(26, null, "0.8.0", "v0.8.0"))
    }

    @Test fun numericOrderingAndSafeActions() {
        assertEquals("下载", AppVersions(null, "v1.0").action)
        assertEquals("更新", AppVersions("1.9", "v1.10").action)
        assertTrue(AppVersions("1.9", "v1.10").canInstall)
        assertFalse(AppVersions("1.10.0", "v1.10").canInstall)
        assertEquals("本机较新", AppVersions("2", "v1.10").action)
        assertFalse(AppVersions("1.0-beta2", "nightly").canInstall)
        assertFalse(AppVersions("1", "").canInstall)
    }

    @Test fun osuChannelsUseTheDatedBuildNumber() {
        assertEquals("更新", AppVersions("2026.1010.0", "2026.1117.0-lazer", true).action)
        assertEquals("已是最新版", AppVersions("2026.1117.0", "2026.1117.0-lazer", true).action)
        assertEquals("本机较新", AppVersions("2026.1204.0-tachyon", "2026.1117.0-lazer", true).action)
    }
    @Test fun starCountsUseCompactUnits() {
        assertEquals("⭐️999", compactStars(999))
        assertEquals("⭐️1K", compactStars(1000))
        assertEquals("⭐️4.5K", compactStars(4500))
        assertEquals("⭐️1M", compactStars(999999))
    }

    @Test fun highlightsOnlyNewerMajorVersions() {
        assertTrue(AppVersions("1.19", "v2.0").majorUpdate)
        assertFalse(AppVersions("1.19", "v1.20").majorUpdate)
        assertFalse(AppVersions("2.0", "v1.20").majorUpdate)
    }
}
