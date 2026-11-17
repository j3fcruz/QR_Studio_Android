package com.patronhubdevs.qrstudio.domain

import com.patronhubdevs.qrstudio.domain.payload.BuildResult
import com.patronhubdevs.qrstudio.domain.payload.Fields
import com.patronhubdevs.qrstudio.domain.payload.PayloadFactory
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.payload.PayloadValidator
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.payload.WifiSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class PayloadValidationTest {
    private fun fields(p: QrPayload) = PayloadValidator.validate(p).map { it.field }

    @Test fun text_blankOrControlCharsOrTooLong() {
        assertEquals(listOf(Fields.TEXT), fields(QrPayload.Text("  ")))
        assertTrue(fields(QrPayload.Text("a\u0000b")).contains(Fields.TEXT))
        assertTrue(fields(QrPayload.Text("x".repeat(2001))).contains(Fields.TEXT))
        assertTrue(fields(QrPayload.Text("ok\nmultiline\ttext")).isEmpty())
    }

    @Test fun url_onlyHttpAndHttps() {
        assertTrue(fields(QrPayload.Url("example.com")).isEmpty())
        assertTrue(fields(QrPayload.Url("https://example.com/path")).isNotEmpty().not())
        for (bad in listOf("javascript:alert(1)", "ftp://example.com", "data:text/html,hi", "file:///etc/passwd", "https://exa mple.com", "https://")) {
            assertEquals("should reject '$bad'", listOf(Fields.URL), fields(QrPayload.Url(bad)))
        }
    }

    @Test fun wifi_passwordRulesPerSecurity() {
        assertEquals(listOf(Fields.PASSWORD), fields(QrPayload.Wifi("N", "short", WifiSecurity.WPA, false)))
        assertTrue(fields(QrPayload.Wifi("N", "12345678", WifiSecurity.WPA, false)).isEmpty())
        assertEquals(listOf(Fields.PASSWORD), fields(QrPayload.Wifi("N", "x".repeat(64), WifiSecurity.WPA3, false)))
        assertTrue(fields(QrPayload.Wifi("N", "abcde", WifiSecurity.WEP, false)).isEmpty())
        assertEquals(listOf(Fields.PASSWORD), fields(QrPayload.Wifi("N", "abcd", WifiSecurity.WEP, false)))
        assertTrue(fields(QrPayload.Wifi("Open", "", WifiSecurity.NONE, false)).isEmpty())
        assertTrue(fields(QrPayload.Wifi("", "12345678", WifiSecurity.WPA, false)).contains(Fields.SSID))
        assertTrue(fields(QrPayload.Wifi("é".repeat(17), "12345678", WifiSecurity.WPA, false)).contains(Fields.SSID)) // 34 bytes
    }

    @Test fun email_phone_validation() {
        for (bad in listOf("foo", "foo@", "@bar.com", "a b@c.com", "a@b")) assertEquals("'$bad'", listOf(Fields.TO), fields(QrPayload.Email(bad)))
        assertTrue(fields(QrPayload.Email("first.last+tag@sub.example.co.uk")).isEmpty())
        assertEquals(listOf(Fields.NUMBER), fields(QrPayload.Phone("12")))
        assertEquals(listOf(Fields.NUMBER), fields(QrPayload.Phone("abc123")))
        assertTrue(fields(QrPayload.Phone("+1 (555) 123-4567")).isEmpty())
    }

    @Test fun geo_ranges() {
        assertEquals(listOf(Fields.LAT), fields(QrPayload.Geo(91.0, 0.0)))
        assertEquals(listOf(Fields.LON), fields(QrPayload.Geo(0.0, -181.0)))
        assertEquals(listOf(Fields.LAT), fields(QrPayload.Geo(Double.NaN, 0.0)))
        assertTrue(fields(QrPayload.Geo(-90.0, 180.0)).isEmpty())
    }

    @Test fun calendar_endMustFollowStart() {
        val s = LocalDateTime.of(2025, 1, 1, 10, 0)
        assertEquals(listOf(Fields.END), fields(QrPayload.CalendarEvent("E", s, s)))
        assertEquals(listOf(Fields.END), fields(QrPayload.CalendarEvent("E", s, s.minusHours(1))))
        assertTrue(fields(QrPayload.CalendarEvent("E", s, s.plusHours(1))).isEmpty())
        assertTrue(fields(QrPayload.CalendarEvent("E", s.toLocalDate().atStartOfDay(), s.toLocalDate().atStartOfDay(), allDay = true)).isEmpty())
    }

    @Test fun contact_needsSomething() {
        assertEquals(listOf(Fields.FIRST), fields(QrPayload.Contact()))
        assertEquals(listOf(Fields.EMAIL), fields(QrPayload.Contact(firstName = "A", email = "nope")))
        assertEquals(listOf(Fields.WEBSITE), fields(QrPayload.Contact(firstName = "A", website = "javascript:x")))
    }

    @Test fun gtinCheckDigit() {
        assertTrue(PayloadValidator.isValidGtin("4006381333931"))
        assertTrue(PayloadValidator.isValidGtin("036000291452"))
        assertTrue(PayloadValidator.isValidGtin("96385074"))
        assertFalse(PayloadValidator.isValidGtin("4006381333932"))
        assertFalse(PayloadValidator.isValidGtin("12345"))
        assertFalse(PayloadValidator.isValidGtin("40063813339x1"))
        assertEquals(listOf(Fields.GTIN), fields(QrPayload.Product("P", gtin = "4006381333932")))
    }

    @Test fun malformedPayloadsCannotBeRegenerated() =
        assertTrue(PayloadValidator.validate(QrPayload.Malformed(PayloadType.WIFI, "WIFI:", "x")).isNotEmpty())

    @Test fun factory_reportsFieldLevelIssues() {
        val r = PayloadFactory.build(PayloadType.URL, mapOf(Fields.URL to ""))
        assertTrue(r is BuildResult.Invalid)
        assertEquals(Fields.URL, (r as BuildResult.Invalid).issues.single().field)

        val geo = PayloadFactory.build(PayloadType.GEO, mapOf(Fields.LAT to "north", Fields.LON to "2,5")) as BuildResult.Invalid
        assertEquals(setOf(Fields.LAT), geo.issues.map { it.field }.toSet())

        val ev = PayloadFactory.build(PayloadType.CALENDAR, mapOf(Fields.EVENT_TITLE to "E", Fields.START to "tomorrow", Fields.END to "2025-01-01 10:00")) as BuildResult.Invalid
        assertEquals(listOf(Fields.START), ev.issues.map { it.field })
    }

    @Test fun factory_acceptsCommaDecimalsAndTrims() {
        val r = PayloadFactory.build(PayloadType.GEO, mapOf(Fields.LAT to " 48,5 ", Fields.LON to "2.25")) as BuildResult.Valid
        assertEquals(QrPayload.Geo(48.5, 2.25), r.payload)
    }
}
