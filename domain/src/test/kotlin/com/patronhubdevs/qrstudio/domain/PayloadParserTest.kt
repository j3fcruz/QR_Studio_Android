package com.patronhubdevs.qrstudio.domain

import com.patronhubdevs.qrstudio.domain.payload.PayloadParser
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.payload.WifiSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class PayloadParserTest {
    private inline fun <reified T : QrPayload> parsed(raw: String): T {
        val p = PayloadParser.parse(raw)
        assertTrue("expected ${T::class.simpleName} but was $p", p is T)
        return p as T
    }

    @Test fun plainText() { assertEquals(QrPayload.Text("hello: world"), PayloadParser.parse("hello: world")) }

    @Test fun urls() {
        assertEquals(QrPayload.Url("https://example.com/a?b=c"), PayloadParser.parse("  https://example.com/a?b=c \n"))
        assertEquals(PayloadType.URL, PayloadParser.parse("www.example.com").type)
        // dangerous schemes are classed as URLs so the security inspector can flag them; they are never opened
        assertEquals(PayloadType.URL, PayloadParser.parse("javascript:alert(1)").type)
        assertEquals(PayloadType.URL, PayloadParser.parse("intent://scan/#Intent;scheme=zxing;end").type)
    }

    @Test fun wifi_standard() {
        val w = parsed<QrPayload.Wifi>("WIFI:T:WPA;S:MyNet;P:secret123;H:true;;")
        assertEquals(QrPayload.Wifi("MyNet", "secret123", WifiSecurity.WPA, true), w)
    }

    @Test fun wifi_escapesAndOrderIndependent() {
        val w = parsed<QrPayload.Wifi>("WIFI:S:a\\;b\\:c;P:p\\\\w;T:WEP;;")
        assertEquals("a;b:c", w.ssid); assertEquals("p\\w", w.password); assertEquals(WifiSecurity.WEP, w.security)
    }

    @Test fun wifi_variants() {
        assertEquals(WifiSecurity.NONE, parsed<QrPayload.Wifi>("WIFI:T:nopass;S:Cafe;;").security)
        assertEquals(WifiSecurity.WPA3, parsed<QrPayload.Wifi>("WIFI:T:SAE;S:N;P:12345678;;").security)
        assertEquals(WifiSecurity.WPA, parsed<QrPayload.Wifi>("wifi:S:N;P:12345678;;").security)
    }

    @Test fun wifi_malformed() {
        assertEquals(PayloadType.WIFI, parsed<QrPayload.Malformed>("WIFI:T:WPA;P:x;;").claimedType)
        assertEquals(PayloadType.WIFI, parsed<QrPayload.Malformed>("WIFI:T:WPA2-EAP;S:Corp;;").claimedType)
    }

    @Test fun mailto() {
        val e = parsed<QrPayload.Email>("mailto:a%40b.com?subject=Hi%20there&body=Line1%0ALine2")
        assertEquals(QrPayload.Email("a@b.com", "Hi there", "Line1\nLine2"), e)
        assertEquals(PayloadType.EMAIL, parsed<QrPayload.Malformed>("mailto:").claimedType)
    }

    @Test fun matmsg() = assertEquals(QrPayload.Email("a@b.com", "S", "B"), PayloadParser.parse("MATMSG:TO:a@b.com;SUB:S;BODY:B;;"))

    @Test fun sms_forms() {
        assertEquals(QrPayload.Sms("+15551234", "hi: there"), PayloadParser.parse("smsto:+15551234:hi: there"))
        assertEquals(QrPayload.Sms("+15551234", "hi there"), PayloadParser.parse("sms:+15551234?body=hi%20there"))
        assertEquals(QrPayload.Sms("5551234", ""), PayloadParser.parse("SMS:5551234"))
        assertEquals(PayloadType.SMS, parsed<QrPayload.Malformed>("smsto:").claimedType)
    }

    @Test fun tel() {
        assertEquals(QrPayload.Phone("+1 555 1234"), PayloadParser.parse("tel:+1%20555%201234"))
        assertEquals(PayloadType.PHONE, parsed<QrPayload.Malformed>("tel:call-me-maybe").claimedType)
    }

    @Test fun geo() {
        assertEquals(QrPayload.Geo(48.858844, 2.294351, ""), PayloadParser.parse("geo:48.858844,2.294351"))
        assertEquals(QrPayload.Geo(1.0, 2.0, "Cafe"), PayloadParser.parse("geo:1,2?q=1,2(Cafe)"))
        assertEquals(PayloadType.GEO, parsed<QrPayload.Malformed>("geo:99,200").claimedType)
        assertEquals(PayloadType.GEO, parsed<QrPayload.Malformed>("geo:abc").claimedType)
    }

    @Test fun vcard_withFoldingGroupsAndParams() {
        val raw = "BEGIN:VCARD\r\nVERSION:3.0\r\nN:Lovelace;Ada;;;\r\nFN:Ada Lovelace\r\nitem1.TEL;TYPE=CELL:+442079460958\r\nEMAIL;TYPE=WORK:ada@example.com\r\nNOTE:Line one\\nLine\r\n  two\r\nEND:VCARD"
        val c = parsed<QrPayload.Contact>(raw)
        assertEquals("Ada", c.firstName); assertEquals("Lovelace", c.lastName)
        assertEquals("+442079460958", c.phone); assertEquals("ada@example.com", c.email)
        assertEquals("Line one\nLine two", c.note)
    }

    @Test fun mecard() {
        val c = parsed<QrPayload.Contact>("MECARD:N:Lovelace,Ada;TEL:12345;EMAIL:ada@example.com;;")
        assertEquals("Ada", c.firstName); assertEquals("Lovelace", c.lastName); assertEquals("12345", c.phone)
    }

    @Test fun event_timedAndAllDay() {
        val e = parsed<QrPayload.CalendarEvent>("BEGIN:VEVENT\nSUMMARY:Launch\nDTSTART:20250314T093000\nDTEND:20250314T104500\nEND:VEVENT")
        assertEquals(LocalDateTime.of(2025, 3, 14, 9, 30), e.start); assertEquals(LocalDateTime.of(2025, 3, 14, 10, 45), e.end)
        val d = parsed<QrPayload.CalendarEvent>("BEGIN:VCALENDAR\nBEGIN:VEVENT\nSUMMARY:Trip\nDTSTART;VALUE=DATE:20251224\nDTEND;VALUE=DATE:20251227\nEND:VEVENT\nEND:VCALENDAR")
        assertTrue(d.allDay); assertEquals(LocalDateTime.of(2025, 12, 26, 0, 0), d.end)
        assertEquals(PayloadType.CALENDAR, parsed<QrPayload.Malformed>("BEGIN:VEVENT\nSUMMARY:x\nEND:VEVENT").claimedType)
        assertEquals(PayloadType.CALENDAR, parsed<QrPayload.Malformed>("BEGIN:VEVENT\nDTSTART:garbage\nEND:VEVENT").claimedType)
    }

    @Test fun product() {
        val p = parsed<QrPayload.Product>("PRODUCT\nName: Mug\nBrand: Acme\nGTIN: 4006381333931")
        assertEquals("Mug", p.name); assertEquals("Acme", p.brand); assertEquals("4006381333931", p.gtin)
        assertEquals(PayloadType.PRODUCT, parsed<QrPayload.Malformed>("PRODUCT\nBrand: x").claimedType)
    }

    @Test fun emptyVCard_isMalformed() = assertEquals(PayloadType.CONTACT, parsed<QrPayload.Malformed>("BEGIN:VCARD\nVERSION:3.0\nEND:VCARD").claimedType)

    @Test fun veryLongInput_isTextAndDoesNotCrash() = assertTrue(PayloadParser.parse("A".repeat(50_000)) is QrPayload.Text)
}
