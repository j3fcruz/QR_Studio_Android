package com.patronhubdevs.qrstudio.domain

import com.patronhubdevs.qrstudio.domain.payload.BuildResult
import com.patronhubdevs.qrstudio.domain.payload.PayloadEncoder
import com.patronhubdevs.qrstudio.domain.payload.PayloadFactory
import com.patronhubdevs.qrstudio.domain.payload.PayloadParser
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.payload.PayloadValidator
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.payload.WifiSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Every supported payload type must survive encode -> parse unchanged (after documented normalisation). */
class PayloadRoundTripTest {
    private fun roundTrip(p: QrPayload): QrPayload {
        assertEquals("sample must be valid: $p", emptyList<Any>(), PayloadValidator.validate(p))
        return PayloadParser.parse(PayloadEncoder.encode(p))
    }

    @Test fun text() = QrPayload.Text("Hello, wörld ✓\nsecond line").let { assertEquals(it, roundTrip(it)) }
    @Test fun url() = QrPayload.Url("https://example.com/a?b=c&d=e#frag").let { assertEquals(it, roundTrip(it)) }
    @Test fun phone() = assertEquals(QrPayload.Phone("+15551234567"), roundTrip(QrPayload.Phone("+1 (555) 123-4567")))

    @Test fun wifi_allSecurityTypesAndTrickyCharacters() {
        for (sec in WifiSecurity.values()) {
            val pw = if (sec == WifiSecurity.NONE) "" else if (sec == WebKeyHolder.WEP) "ab;cd" else "p;a:s\\s\"w,rd"
            val p = QrPayload.Wifi("Net;work:1,\"x\"\\", pw, sec, hidden = sec == WifiSecurity.WPA)
            val valid = PayloadValidator.validate(p).isEmpty()
            if (valid) assertEquals(p, roundTrip(p)) else assertEquals(p, PayloadParser.parse(PayloadEncoder.encode(p)))
        }
    }

    @Test fun email() = QrPayload.Email("a@b.com", "Hi & bye?", "Line1\nLine2 100%").let { assertEquals(it, roundTrip(it)) }
    @Test fun sms() = QrPayload.Sms("+15551234", "hello: world").let { assertEquals(it, roundTrip(it)) }
    @Test fun geo() = QrPayload.Geo(-33.8688, 151.2093, "Sydney (Opera)").let { assertEquals(it, roundTrip(it)) }

    @Test fun contact() {
        val p = QrPayload.Contact("Ada", "Lovelace", "Analytical; Engines, Inc", "Programmer", "+442079460958", "ada@example.com",
            "https://example.com", "1 Main St, London", "Line1\nLine2")
        assertEquals(p, roundTrip(p))
    }

    @Test fun event_timed() {
        val p = QrPayload.CalendarEvent("Launch; v2", LocalDateTime.of(2025, 3, 14, 9, 30), LocalDateTime.of(2025, 3, 14, 10, 45), false, "Room 5, Floor 2", "Bring laptop; charger")
        assertEquals(p, roundTrip(p))
    }

    @Test fun event_allDay() {
        val p = QrPayload.CalendarEvent("Holiday", LocalDateTime.of(2025, 12, 24, 0, 0), LocalDateTime.of(2025, 12, 26, 0, 0), true)
        assertEquals(p, roundTrip(p))
    }

    @Test fun product() {
        val p = QrPayload.Product("Mug", "Acme", "4006381333931", "SKU-1", "9.99 EUR", "https://example.com/mug", "Ceramic")
        assertEquals(p, roundTrip(p))
    }

    @Test fun business() {
        val p = QrPayload.Business("Joe's Cafe", "Cafe", "+15551234567", "hi@joes.example", "https://joes.example", "5 Elm St", "Mon-Fri 8-17")
        assertEquals(p, roundTrip(p))
    }

    @Test fun factoryFieldsRoundTrip_forEveryType() {
        val samples = listOf(
            QrPayload.Text("hi"), QrPayload.Url("https://example.com"), QrPayload.Wifi("N", "12345678", WifiSecurity.WPA3, true),
            QrPayload.Contact("A", "B", "", "", "+123456", "a@b.co", "", "", ""), QrPayload.Email("a@b.com", "s", "b"),
            QrPayload.Sms("+123456", "m"), QrPayload.Phone("+123456"),
            QrPayload.CalendarEvent("E", LocalDateTime.of(2025, 1, 2, 3, 4), LocalDateTime.of(2025, 1, 2, 5, 6)),
            QrPayload.CalendarEvent("E", LocalDateTime.of(2025, 1, 2, 0, 0), LocalDateTime.of(2025, 1, 3, 0, 0), true),
            QrPayload.Geo(1.5, -2.5, "x"), QrPayload.Product("P", "B", "4006381333931", "S", "1", "https://e.co", "d"),
            QrPayload.Business("Biz", "C", "+123456", "a@b.co", "https://e.co", "addr", "hours"),
        )
        assertEquals("all 11 types covered", PayloadType.values().size, samples.map { it.type }.toSet().size)
        for (p in samples) {
            val result = PayloadFactory.build(PayloadFactory.editableType(p), PayloadFactory.fieldsOf(p))
            assertTrue("build failed for $p: $result", result is BuildResult.Valid)
            assertEquals(p, (result as BuildResult.Valid).payload)
        }
    }
}

private object WebKeyHolder { val WEP = WifiSecurity.WEP }
