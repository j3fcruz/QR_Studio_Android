package com.patronhubdevs.qrstudio.qr

import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

class SvgAndStyleTest {
    private fun parseXml(svg: String) = DocumentBuilderFactory.newInstance().apply {
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }.newDocumentBuilder().parse(svg.byteInputStream())

    @Test fun svg_isWellFormedAndDoesNotLeakThePayload() {
        val secret = "SECRET-TOKEN-12345"
        val svg = QrDesign.create("https://example.com/?t=$secret", QrStyle(foreground = 0xFF0B3D91.toInt())).toSvg(512).svg
        val doc = parseXml(svg)
        assertEquals("svg", doc.documentElement.tagName)
        assertTrue(doc.documentElement.getAttribute("viewBox").startsWith("0 0 "))
        assertEquals("512", doc.documentElement.getAttribute("width"))
        assertTrue(svg.contains("#0B3D91")); assertTrue(svg.contains("#FFFFFF"))
        assertFalse("payload must not appear in the SVG", svg.contains(secret))
        assertFalse(svg.contains("<title")); assertFalse(svg.contains("<script"))
    }

    @Test fun svg_squareModulesAreCoalescedIntoOnePath() {
        val svg = QrDesign.create("HELLO", QrStyle()).toSvg().svg
        // Painter's order is preserved while neighbours of the same colour merge: bg | data+outer1 | hole1 | inner1+outer2 | hole2 | inner2+outer3 | hole3 | inner3
        assertEquals(8, Regex("<path ").findAll(svg).count())
        assertFalse(svg.contains("<rect"))
    }

    @Test fun svg_styledShapes() {
        val dots = QrDesign.create("HELLO", QrStyle(dots = DotStyle.DOTS, corners = CornerStyle.ROUNDED)).toSvg().svg
        assertTrue(dots.contains("<circle")); assertTrue(dots.contains("rx=\"2\""))
        parseXml(dots)
        assertTrue(QrDesign.create("HELLO", QrStyle(dots = DotStyle.ROUNDED)).toSvg().svg.contains("rx=\"0.3\""))
    }

    @Test fun svg_logoOnlyEmbeddedWhenPngBytesProvided() {
        fun logo(png: ByteArray?) = LogoSpec(2, 2, IntArray(4) { 0xFFFF0000.toInt() }, 0.15, png)
        val without = QrDesign.create("HELLO WORLD", QrStyle(errorCorrection = ErrorCorrectionLevel.H, logo = logo(null))).toSvg()
        assertFalse(without.logoEmbedded); assertFalse(without.svg.contains("<image"))
        val with = QrDesign.create("HELLO WORLD", QrStyle(errorCorrection = ErrorCorrectionLevel.H, logo = logo(byteArrayOf(1, 2, 3)))).toSvg()
        assertTrue(with.logoEmbedded); assertTrue(with.svg.contains("data:image/png;base64,AQID")); parseXml(with.svg)
    }

    @Test fun styleCodec_roundTrip() {
        val style = QrStyle(0xFF0B3D91.toInt(), 0xFFFFF4D6.toInt(), DotStyle.DOTS, CornerStyle.ROUNDED, ErrorCorrectionLevel.Q, 3,
            LogoSpec(1, 1, intArrayOf(0), 0.2))
        val text = StyleCodec.encode(style)
        assertEquals("fg=FF0B3D91;bg=FFFFF4D6;dots=DOTS;corners=ROUNDED;ec=Q;quiet=3;logo=0.200", text)
        val d = StyleCodec.decode(text)
        assertEquals(style.copy(logo = null), d.style); assertEquals(0.2, d.logoFraction, 1e-9)
    }

    @Test fun styleCodec_toleratesGarbage() {
        assertEquals(QrStyle(), StyleCodec.decode(null).style)
        assertEquals(QrStyle(), StyleCodec.decode("").style)
        assertEquals(QrStyle(), StyleCodec.decode("%%%;;==;fg=zzz;dots=NOPE;ec=;quiet=abc").style)
        assertEquals(QrStyle(), StyleCodec.decode("x".repeat(10_000)).style)
        assertEquals(16, StyleCodec.decode("quiet=999").style.quietZoneModules)
        assertEquals(0.5, StyleCodec.decode("logo=9").logoFraction, 0.0)
        assertEquals(0.0, StyleCodec.decode("logo=NaN").logoFraction, 0.0)
    }

    @Test fun parseColor() {
        assertEquals(0xFF112233.toInt(), StyleCodec.parseColor("#112233"))
        assertEquals(0xFF112233.toInt(), StyleCodec.parseColor("80112233")) // alpha ignored
        assertNull(StyleCodec.parseColor("#12")); assertNull(StyleCodec.parseColor("nothex"))
    }
}
