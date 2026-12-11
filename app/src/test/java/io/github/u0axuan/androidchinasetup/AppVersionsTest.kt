package io.github.u0axuan.androidchinasetup

import org.junit.Assert.*
import org.junit.Test

class AppVersionsTest {
    @Test fun numericOrderingAndSafeActions() {
        assertEquals("下载", AppVersions(null, "v1.0").action)
        assertEquals("更新", AppVersions("1.9", "v1.10").action)
        assertTrue(AppVersions("1.9", "v1.10").canInstall)
        assertFalse(AppVersions("1.10.0", "v1.10").canInstall)
        assertEquals("本机较新", AppVersions("2", "v1.10").action)
        assertFalse(AppVersions("1.0-beta2", "nightly").canInstall)
        assertFalse(AppVersions("1", "").canInstall)
    }
}
