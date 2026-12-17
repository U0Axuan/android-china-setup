package io.github.u0axuan.androidchinasetup

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseDateTest {
    private val info = UpstreamInfo(version = "v1", publishedAt = "2026-12-16T17:30:00Z")

    @Test fun localCalendarDay() {
        assertEquals("2026-12-17", info.releaseDate(ZoneId.of("Asia/Shanghai")).toString())
        assertEquals("2026-12-16", info.releaseDate(ZoneId.of("UTC")).toString())
    }

    @Test fun noUnverifiedDates() {
        assertNull(info.copy(version = "").releaseDate())
        assertNull(info.copy(publishedAt = "").releaseDate())
        assertNull(info.copy(publishedAt = "null").releaseDate())
    }
}
