package io.github.u0axuan.androidchinasetup

import org.junit.Assert.*
import org.junit.Test

class ReleaseRefreshTest {
    private val goofish = CatalogApp("Goofish Lite", "", "", "", "", "",
        repository = "U0Axuan/goofish-lite", packageName = "io.github.u0axuan.goofishlite")

    @Test fun catalogBeatsStaleCacheWithoutBorrowingItsDate() {
        val old = UpstreamInfo(version = "v0.5.5", publishedAt = "2026-12-01T12:00:00Z")
        val result = old.withCatalogVersion("v0.8.1")
        assertEquals("v0.8.1", result.version)
        assertNull(result.releaseDate())
        assertEquals("更新", AppVersions("0.7.0", result.version).action)
        assertSame(old, old.withCatalogVersion("v0.5.5"))
        assertSame(old, old.withCatalogVersion("v0.4.9"))
        assertSame(old, old.withCatalogVersion("nightly"))
    }

    @Test fun manualRefreshIncludesVisibleAndInstalledOnly() {
        val other = goofish.copy(repository = "other/app", packageName = "other.app")
        val hidden = other.copy(repository = "hidden/app", packageName = "hidden.app")
        val external = other.copy(repository = "")
        assertEquals(listOf(goofish, other), refreshTargets(listOf(goofish, other, hidden, external),
            setOf(other.packageName), setOf(goofish.catalogId)))
    }

    @Test fun missingSuccessAndExpiredInstalledVersionAreRetryable() {
        assertTrue(needsReleaseCheck(0, 100, false))
        assertTrue(needsReleaseCheck(100, 3600100, true))
        assertFalse(needsReleaseCheck(100, 3600100, false))
        assertFalse(needsReleaseCheck(100, 3600099, true))
    }
}
