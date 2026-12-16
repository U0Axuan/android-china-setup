package io.github.u0axuan.androidchinasetup

import org.junit.Assert.*
import org.junit.Test

class PartialResponseTest {
    @Test fun onlyAcceptsTheExpectedRemainder() {
        assertEquals(300L, PartialResponse.acceptRange("bytes 100-299/300", "\"abc\"", "\"abc\"", 100, 300))
        assertNull(PartialResponse.acceptRange("bytes 0-299/300", "\"abc\"", "\"abc\"", 100, 300))
        assertNull(PartialResponse.acceptRange("bytes 100-199/300", "\"abc\"", "\"abc\"", 100, 300))
        assertNull(PartialResponse.acceptRange("bytes 100-299/300", "\"new\"", "\"abc\"", 100, 300))
        assertNull(PartialResponse.acceptRange("bytes 100-299/300", null, null, 100, 400))
        assertNull(PartialResponse.strongTag("W/\"abc\""))
    }
}
