package com.patronhubdevs.qrstudio.domain

import com.patronhubdevs.qrstudio.domain.export.FileNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamesTest {
    @Test fun sanitize_removesPathsAndControlCharacters() {
        assertEquals("etc_passwd", FileNames.sanitize("../../etc/passwd"))
        assertEquals("a_b", FileNames.sanitize("a\u0000\n b"))
        assertEquals("Wi-Fi_My_Net", FileNames.sanitize("Wi-Fi: My Net"))
        assertFalse(FileNames.sanitize("C:\\Users\\x\\file").contains('\\'))
    }

    @Test fun sanitize_fallsBackAndBoundsLength() {
        assertEquals("qr-code", FileNames.sanitize("   "))
        assertEquals("qr-code", FileNames.sanitize("////"))
        assertEquals("qr-code", FileNames.sanitize("😀😀"))
        assertEquals("custom", FileNames.sanitize("", "custom"))
        assertTrue(FileNames.sanitize("x".repeat(500)).length <= 60)
    }

    @Test fun withTimestamp_isDeterministicUtc() =
        assertEquals("My_QR-20250314-093000.png", FileNames.withTimestamp("My QR", 1_741_944_600_000L, "png"))
}
