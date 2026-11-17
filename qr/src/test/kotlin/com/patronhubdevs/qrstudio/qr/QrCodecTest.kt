package com.patronhubdevs.qrstudio.qr

import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel
import com.patronhubdevs.qrstudio.domain.payload.PayloadEncoder
import com.patronhubdevs.qrstudio.domain.payload.PayloadParser
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.payload.WifiSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class QrCodecTest {
    @Test fun smallestVersionSize() {
        assertEquals(21, QrMatrixEncoder.encode("HELLO", ErrorCorrectionLevel.M).size)
        assertTrue(QrMatrixEncoder.encode("HELLO", ErrorCorrectionLevel.H).size >= 21)
    }

    @Test fun encodingIsDeterministic() {
        val a = QrMatrixEncoder.encode("https://example.com", ErrorCorrectionLevel.Q)
        val b = QrMatrixEncoder.encode("https://example.com", ErrorCorrectionLevel.Q)
        assertTrue(a.contentEquals(b))
    }

    @Test fun higherErrorCorrectionNeverShrinksTheSymbol() {
        val sizes = ErrorCorrectionLevel.values().map { QrMatrixEncoder.encode("x".repeat(120), it).size }
        assertEquals(sizes.sorted(), sizes)
    }

    @Test fun contentTooLong_isReportedNotCrashed() {
        assertThrows(QrTooLargeException::class.java) { QrMatrixEncoder.encode("x".repeat(4000), ErrorCorrectionLevel.L) }
        assertThrows(QrTooLargeException::class.java) { QrMatrixEncoder.encode("x".repeat(2000), ErrorCorrectionLevel.H) }
    }

    @Test fun maximumCapacityIsReachableAtLowLevel() = assertTrue(QrMatrixEncoder.encode("x".repeat(2900), ErrorCorrectionLevel.L).size == 177)

    /** Encode -> render -> decode with ZXing for every payload type; the decoded text must equal the encoded text and re-parse to the payload. */
    @Test fun everyPayloadType_survivesRenderAndDecode() {
        val payloads = listOf(
            QrPayload.Text("Hello, wörld ✓ 😀"), QrPayload.Url("https://example.com/a?b=c&d=é#f"),
            QrPayload.Wifi("Net;work", "p;a:ss\\w\"rd", WifiSecurity.WPA, true), QrPayload.Email("a@b.com", "Hi & bye", "Line1\nLine2"),
            QrPayload.Sms("+15551234", "hello: world"), QrPayload.Phone("+15551234567"), QrPayload.Geo(-33.8688, 151.2093, "Sydney"),
            QrPayload.Contact("Ada", "Lovelace", "Engines; Inc", "Programmer", "+442079460958", "ada@example.com", "https://example.com", "1 Main St", "Note"),
            QrPayload.CalendarEvent("Launch", LocalDateTime.of(2025, 3, 14, 9, 30), LocalDateTime.of(2025, 3, 14, 10, 45), false, "Room 5", "Bring laptop"),
            QrPayload.Product("Mug", "Acme", "4006381333931", "SKU-1", "9.99", "https://example.com/mug", "Ceramic"),
            QrPayload.Business("Joe's Cafe", "Cafe", "+15551234567", "hi@joes.example", "https://joes.example", "5 Elm St", "Mon-Fri 8-17"),
        )
        for (p in payloads) {
            val text = PayloadEncoder.encode(p)
            val design = QrDesign.create(text, QrStyle())
            val report = design.verify()
            assertEquals("$p -> ${report.messages}", ReadabilityLevel.VERIFIED, report.level)
            assertTrue("$p re-parses to the same type", PayloadParser.parse(text).type == p.type)
        }
    }

    /** Regression: this valid symbol is not found by ZXing at 0 degrees (found at 90/180/270). The verifier must handle it. */
    @Test fun orientationSensitiveSymbol_isStillVerifiedAndReportsOrientations() {
        val text = "BEGIN:VEVENT\nSUMMARY:Launch\nDTSTART:20250314T093000\nDTEND:20250314T104500\nLOCATION:Room 5\nDESCRIPTION:Bring laptop\nEND:VEVENT"
        val r = QrDesign.create(text, QrStyle()).verify()
        assertEquals(r.messages.toString(), ReadabilityLevel.VERIFIED, r.level)
        assertTrue(r.checks.first().orientations in ReadabilityVerifier.MIN_ORIENTATIONS_PRIMARY..4)
    }

    @Test fun renderedGeometry() {
        val design = QrDesign.create("HELLO", QrStyle(foreground = 0xFF112233.toInt(), background = 0xFFFFEEDD.toInt()))
        val img = design.render(500)
        val total = design.layout.totalModules
        assertEquals(total, 21 + 8)
        assertEquals(img.width, img.height)
        assertEquals(0, img.width % total)
        assertTrue(img.width <= 500 && img.width > 500 - total)
        val mod = img.width / total
        assertEquals(0xFFFFEEDD.toInt(), img.argb[0])                                   // quiet zone is background
        assertEquals(0xFF112233.toInt(), img.argb[(4 * mod + mod / 2) * img.width + 4 * mod + mod / 2]) // first finder module is foreground
        assertTrue("never below one pixel per module", design.render(1).width == total)
    }

    @Test fun styledOutputsAreActuallyDifferent() {
        val base = QrDesign.create("https://example.com", QrStyle()).render(400).argb
        for (s in listOf(QrStyle(dots = DotStyle.ROUNDED), QrStyle(dots = DotStyle.DOTS), QrStyle(corners = CornerStyle.ROUNDED), QrStyle(corners = CornerStyle.CIRCLE))) {
            assertFalse("$s", base.contentEquals(QrDesign.create("https://example.com", s).render(400).argb))
        }
    }

    @Test fun quietZoneIsClamped() {
        assertEquals(21 + 32, QrDesign.create("HELLO", QrStyle(quietZoneModules = 99)).layout.totalModules)
        assertEquals(21, QrDesign.create("HELLO", QrStyle(quietZoneModules = -3)).layout.totalModules)
    }
}
