package io.github.u0axuan.androidchinasetup

import org.junit.Assert.*
import org.junit.Test

class ReadmeSourceTest {
    @Test fun longTextRoundTripsWithoutPreviewLimits() {
        val original = ("# 标题\r\n\r\n  A **B** ![img](example.png) <details>\t  \n").repeat(3000) +
            "z".repeat(15000) + "\n最后一行  "
        val text = ReadmeSource.read(original.reader())
        assertEquals(original, ReadmeSource.blocks(text).joinToString(""))
    }

    @Test fun unicodeAndLineBreaksRemainIntact() {
        for (pair in listOf("😀", "\r\n")) {
            val original = "a".repeat(4095) + pair + "b"
            val chunks = ReadmeSource.blocks(original)
            assertTrue(chunks.last().startsWith(pair))
            assertEquals(original, chunks.joinToString(""))
        }
    }

    @Test fun oversizeInputNeverMasqueradesAsComplete() {
        assertEquals("abc", ReadmeSource.read("abc".reader(), 3))
        assertThrows(IllegalArgumentException::class.java) { ReadmeSource.read("abcd".reader(), 3) }
    }
}
