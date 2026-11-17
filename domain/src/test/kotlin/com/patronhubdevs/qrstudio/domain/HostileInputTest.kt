package com.patronhubdevs.qrstudio.domain

import com.patronhubdevs.qrstudio.domain.payload.PayloadEncoder
import com.patronhubdevs.qrstudio.domain.payload.PayloadFactory
import com.patronhubdevs.qrstudio.domain.payload.PayloadParser
import com.patronhubdevs.qrstudio.domain.payload.PayloadValidator
import com.patronhubdevs.qrstudio.domain.security.UrlInspector
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** Parsing hostile or random content must never throw and never loop forever. */
class HostileInputTest {
    private val prefixes = listOf(
        "", "WIFI:", "BEGIN:VCARD\n", "BEGIN:VEVENT\n", "BEGIN:VCALENDAR\n", "MECARD:", "mailto:", "MATMSG:", "smsto:", "sms:", "tel:", "geo:",
        "PRODUCT\n", "https://", "http://", "javascript:", "www.", "BEGIN:VCARD\nN:", "WIFI:S:", "DTSTART:", "%", "\\", ";;;;",
    )
    private val alphabet = "abcXYZ019 :;,\\%@#?&=/\n\r\t\u0000\u202E\uD83D\uDE00é\u0430[]()\"'"

    @Test fun randomInputNeverThrows() {
        val rnd = Random(42)
        repeat(30_000) {
            val sb = StringBuilder(prefixes[rnd.nextInt(prefixes.size)])
            repeat(rnd.nextInt(60)) { sb.append(alphabet[rnd.nextInt(alphabet.length)]) }
            val raw = sb.toString()
            val parsed = PayloadParser.parse(raw)
            assertNotNull(parsed)
            PayloadEncoder.encode(parsed)
            PayloadValidator.validate(parsed)
            PayloadFactory.defaultTitle(parsed)
            UrlInspector.inspect(raw)
        }
    }

    @Test fun pathologicalShapes() {
        val shapes = listOf(
            "\\".repeat(10_001), ";".repeat(10_001), "WIFI:" + "S:a;".repeat(3_000), "BEGIN:VCARD\n" + "TEL:1\n".repeat(3_000),
            "https://" + "a.".repeat(5_000) + "com", "https://[" + "1:".repeat(3_000), "%".repeat(10_001), "https://example.com:" + "9".repeat(5_000),
            "geo:" + "1,".repeat(5_000), "BEGIN:VEVENT\nDTSTART:" + "9".repeat(5_000),
        )
        val start = System.nanoTime()
        for (s in shapes) { PayloadParser.parse(s); UrlInspector.inspect(s) }
        assertTrue("took too long", (System.nanoTime() - start) / 1_000_000 < 5_000)
    }

    @Test fun controlAndBidiCharactersInUrlsAreFlagged() {
        val r = UrlInspector.inspect("https://example.com/\u0007bell")
        assertTrue(r.findings.any { it.kind.name == "CONTROL_OR_WHITESPACE" })
    }
}
