package com.patronhubdevs.qrstudio.qr

import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Includes negative controls: the verifier must be capable of saying no, otherwise "VERIFIED" would mean nothing. */
class ReadabilityTest {
    private val text = "https://example.com/menu?table=12"
    private fun report(style: QrStyle, content: String = text) = QrDesign.create(content, style).verify()

    private fun logo(fraction: Double, color: Int = 0xFFCC2200.toInt()): LogoSpec {
        val s = 64
        val px = IntArray(s * s) { i -> val x = i % s; val y = i / s; if ((x - 32) * (x - 32) + (y - 32) * (y - 32) < 28 * 28) color else 0x00000000 }
        return LogoSpec(s, s, px, fraction)
    }

    @Test fun defaultBlackOnWhite_isVerified() {
        val r = report(QrStyle())
        assertEquals(r.messages.toString(), ReadabilityLevel.VERIFIED, r.level)
        assertTrue(r.checks.all { it.decoded && it.matches }); assertTrue(r.blurDecoded); assertEquals(21.0, r.contrastRatio, 0.01)
    }

    @Test fun everyDotCornerAndLevelCombination_hasAnHonestReportConsistentWithADirectDecode() {
        for (ec in ErrorCorrectionLevel.values()) for (d in DotStyle.values()) for (c in CornerStyle.values()) {
            val r = report(QrStyle(dots = d, corners = c, errorCorrection = ec))
            val primary = r.checks.first()
            if (r.level == ReadabilityLevel.VERIFIED) assertTrue("$ec/$d/$c", primary.decoded && primary.matches && r.blurDecoded && r.checks.all { it.decoded })
            if (!primary.decoded) assertEquals("$ec/$d/$c", ReadabilityLevel.FAILED, r.level)
        }
    }

    @Test fun lowContrast_isFailedOrWarned_neverVerified() {
        val faint = report(QrStyle(foreground = 0xFFE0E0E0.toInt(), background = 0xFFFFFFFF.toInt()))
        assertEquals(ReadabilityLevel.FAILED, faint.level)
        val medium = report(QrStyle(foreground = 0xFF8A8A8A.toInt(), background = 0xFFFFFFFF.toInt()))
        assertNotEquals(ReadabilityLevel.VERIFIED, medium.level)
        assertTrue(medium.contrastRatio < 3.5)
    }

    @Test fun invertedColours_areNotVerified() {
        val r = report(QrStyle(foreground = 0xFFFFFFFF.toInt(), background = 0xFF000000.toInt()))
        assertEquals(ReadabilityLevel.FAILED, r.level); assertTrue(r.invertedOnly)
    }

    @Test fun coloredButContrastyDesign_canBeVerified() {
        val r = report(QrStyle(foreground = 0xFF0B3D91.toInt(), background = 0xFFFFF4D6.toInt()))
        assertEquals(r.messages.toString(), ReadabilityLevel.VERIFIED, r.level)
    }

    @Test fun mismatchedExpectedText_isFailed() {
        val design = QrDesign.create(text, QrStyle())
        val r = ReadabilityVerifier.verify(design.layout, design.style, "something else")
        assertEquals(ReadabilityLevel.FAILED, r.level); assertFalse(r.checks.first().matches)
    }

    @Test fun smallLogoAtHighCorrection_passesTheDecodeTest() {
        val style = QrStyle(errorCorrection = ErrorCorrectionLevel.H, logo = logo(0.18))
        val d = QrDesign.create(text, style)
        assertTrue("area ${d.layout.logoAreaFraction}", d.layout.logoAreaFraction <= 0.10 + 1e-9)
        assertEquals(d.verify().messages.toString(), ReadabilityLevel.VERIFIED, d.verify().level)
    }

    @Test fun logoOverTheConservativeLimit_isWarnedEvenIfItStillDecodes() {
        val d = QrDesign.create(text, QrStyle(errorCorrection = ErrorCorrectionLevel.H, logo = logo(0.30)))
        val r = d.verify()
        assertTrue(d.layout.logoAreaFraction > 0.10)
        assertNotEquals(ReadabilityLevel.VERIFIED, r.level)
        assertTrue(r.messages.any { it.contains("logo", ignoreCase = true) })
    }

    @Test fun logoAtLowestLevel_isNotRecommended() {
        val r = report(QrStyle(errorCorrection = ErrorCorrectionLevel.L, logo = logo(0.10)))
        assertNotEquals(ReadabilityLevel.VERIFIED, r.level)
    }

    @Test fun hugeLogo_destroysTheCodeAndIsFailed() {
        val d = QrDesign.create(text, QrStyle(errorCorrection = ErrorCorrectionLevel.M, logo = logo(0.50, 0xFF000000.toInt())))
        val r = d.verify()
        assertEquals(r.messages.toString(), ReadabilityLevel.FAILED, r.level)
        assertFalse(r.checks.first().decoded)
    }

    @Test fun smallQuietZone_isWarned() {
        val r = report(QrStyle(quietZoneModules = 1))
        assertNotEquals(ReadabilityLevel.VERIFIED, r.level)
        assertTrue(r.messages.any { it.contains("border") })
    }

    @Test fun contrastMath() {
        assertEquals(21.0, ReadabilityVerifier.contrastRatio(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.001)
        assertEquals(1.0, ReadabilityVerifier.contrastRatio(0xFF777777.toInt(), 0xFF777777.toInt()), 0.001)
    }

    @Test fun logoDimensionMismatch_isRejected() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { LogoSpec(4, 4, IntArray(3), 0.1) }
    }
}
