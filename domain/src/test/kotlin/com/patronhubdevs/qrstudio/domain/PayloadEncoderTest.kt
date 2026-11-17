package com.patronhubdevs.qrstudio.domain

import com.patronhubdevs.qrstudio.domain.payload.PayloadEncoder
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.payload.WifiSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class PayloadEncoderTest {
    @Test fun text_isEncodedVerbatim() = assertEquals("héllo\nworld", PayloadEncoder.encode(QrPayload.Text("héllo\nworld")))

    @Test fun url_withoutScheme_getsHttps() {
        assertEquals("https://example.com", PayloadEncoder.encode(QrPayload.Url("example.com")))
        assertEquals("https://localhost:8080/x", PayloadEncoder.encode(QrPayload.Url("localhost:8080/x")))
        assertEquals("http://a.example", PayloadEncoder.encode(QrPayload.Url(" http://a.example ")))
    }

    @Test fun wifi_wpa() = assertEquals("WIFI:T:WPA;S:MyNet;P:pass1234;;", PayloadEncoder.encode(QrPayload.Wifi("MyNet", "pass1234", WifiSecurity.WPA, false)))

    @Test fun wifi_hiddenAndWpa3() =
        assertEquals("WIFI:T:SAE;S:N;P:12345678;H:true;;", PayloadEncoder.encode(QrPayload.Wifi("N", "12345678", WifiSecurity.WPA3, true)))

    @Test fun wifi_open_omitsPassword() = assertEquals("WIFI:T:nopass;S:Cafe;;", PayloadEncoder.encode(QrPayload.Wifi("Cafe", "ignored", WifiSecurity.NONE, false)))

    @Test fun wifi_specialCharactersAreEscaped() {
        val s = PayloadEncoder.encode(QrPayload.Wifi("a;b:c,d\"e\\f", "p;w", WifiSecurity.WPA, false))
        assertEquals("WIFI:T:WPA;S:a\\;b\\:c\\,d\\\"e\\\\f;P:p\\;w;;", s)
    }

    @Test fun phone_isNormalised() = assertEquals("tel:+15551234567", PayloadEncoder.encode(QrPayload.Phone("+1 (555) 123-4567")))

    @Test fun sms() {
        assertEquals("smsto:+15551234:hi: there", PayloadEncoder.encode(QrPayload.Sms("+1 555 1234", "hi: there")))
        assertEquals("smsto:5551234", PayloadEncoder.encode(QrPayload.Sms("555-1234")))
    }

    @Test fun email_percentEncodesParameters() {
        assertEquals("mailto:a@b.com?subject=Hello%20World&body=Line1%0ALine2",
            PayloadEncoder.encode(QrPayload.Email("a@b.com", "Hello World", "Line1\nLine2")))
        assertEquals("mailto:a@b.com", PayloadEncoder.encode(QrPayload.Email("a@b.com")))
    }

    @Test fun geo() {
        assertEquals("geo:48.858844,2.294351", PayloadEncoder.encode(QrPayload.Geo(48.858844, 2.294351)))
        assertEquals("geo:-33.868800,151.209300?q=Sydney%20Opera", PayloadEncoder.encode(QrPayload.Geo(-33.8688, 151.2093, "Sydney Opera")))
    }

    @Test fun contact_isVCard30() {
        val s = PayloadEncoder.encode(QrPayload.Contact(firstName = "Ada", lastName = "Lovelace", organization = "A; B", phone = "+44 20 7946 0958", email = "ada@example.com"))
        assertTrue(s.startsWith("BEGIN:VCARD\nVERSION:3.0\n"))
        assertTrue(s.contains("N:Lovelace;Ada;;;"))
        assertTrue(s.contains("FN:Ada Lovelace"))
        assertTrue(s.contains("ORG:A\\; B"))
        assertTrue(s.contains("TEL:+442079460958"))
        assertTrue(s.endsWith("END:VCARD"))
    }

    @Test fun event_timed() {
        val s = PayloadEncoder.encode(QrPayload.CalendarEvent("Launch", LocalDateTime.of(2025, 3, 14, 9, 30), LocalDateTime.of(2025, 3, 14, 10, 45), location = "Room 5, Floor 2"))
        assertEquals("BEGIN:VEVENT\nSUMMARY:Launch\nDTSTART:20250314T093000\nDTEND:20250314T104500\nLOCATION:Room 5\\, Floor 2\nEND:VEVENT", s)
    }

    @Test fun event_allDay_endIsExclusiveInIcal() {
        val s = PayloadEncoder.encode(QrPayload.CalendarEvent("Holiday", LocalDateTime.of(2025, 12, 24, 0, 0), LocalDateTime.of(2025, 12, 26, 0, 0), allDay = true))
        assertTrue(s.contains("DTSTART;VALUE=DATE:20251224"))
        assertTrue(s.contains("DTEND;VALUE=DATE:20251227"))
    }

    @Test fun product_isStructuredText() {
        val s = PayloadEncoder.encode(QrPayload.Product("Mug", brand = "Acme", gtin = "4006381333931", description = "Line1\nLine2"))
        assertEquals("PRODUCT\nName: Mug\nBrand: Acme\nGTIN: 4006381333931\nDescription: Line1 Line2", s)
    }

    @Test fun business_isVCardWithOrg() {
        val s = PayloadEncoder.encode(QrPayload.Business("Joe's Cafe", category = "Cafe", hours = "Mon-Fri 8-17"))
        assertTrue(s.contains("ORG:Joe's Cafe"))
        assertTrue(s.contains("CATEGORIES:Cafe"))
        assertTrue(s.contains("NOTE:Hours: Mon-Fri 8-17"))
    }
}
