package com.patronhubdevs.qrstudio.domain.payload

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Serialises typed payloads into the text that is stored inside a QR code, using de-facto standard formats
 * (WIFI:, vCard 3.0, mailto:, smsto:, tel:, VEVENT, geo:). Call [PayloadValidator] first; encoding itself never throws.
 */
object PayloadEncoder {
    private val ICAL_DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.ROOT)
    private val ICAL_DATE = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.ROOT)

    fun encode(payload: QrPayload): String = when (payload) {
        is QrPayload.Text -> payload.text
        is QrPayload.Url -> normalizeUrl(payload.url)
        is QrPayload.Wifi -> encodeWifi(payload)
        is QrPayload.Contact -> encodeContact(payload)
        is QrPayload.Email -> encodeEmail(payload)
        is QrPayload.Sms -> encodeSms(payload)
        is QrPayload.Phone -> "tel:" + TextUtils.normalizePhone(payload.number)
        is QrPayload.CalendarEvent -> encodeEvent(payload)
        is QrPayload.Geo -> encodeGeo(payload)
        is QrPayload.Product -> encodeProduct(payload)
        is QrPayload.Business -> encodeBusiness(payload)
        is QrPayload.Malformed -> payload.raw
    }

    /** Adds `https://` when the user typed a bare address such as `example.com/path` or `localhost:8080`. */
    fun normalizeUrl(input: String): String {
        val s = input.trim()
        val hasScheme = Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(s)
        val hostPort = Regex("^[^/?#:]+:\\d+([/?#].*)?$").matches(s)
        return if (!hasScheme || hostPort) "https://$s" else s
    }

    private fun encodeWifi(w: QrPayload.Wifi): String {
        val special = "\\;,:\""
        val type = when (w.security) {
            WifiSecurity.WPA -> "WPA"
            WifiSecurity.WPA3 -> "SAE"
            WifiSecurity.WEP -> "WEP"
            WifiSecurity.NONE -> "nopass"
        }
        val sb = StringBuilder("WIFI:T:").append(type).append(";S:").append(TextUtils.escape(w.ssid, special)).append(';')
        if (w.security != WifiSecurity.NONE && w.password.isNotEmpty()) {
            sb.append("P:").append(TextUtils.escape(w.password, special)).append(';')
        }
        if (w.hidden) sb.append("H:true;")
        return sb.append(';').toString()
    }

    private fun encodeContact(c: QrPayload.Contact): String {
        val lines = ArrayList<String>()
        lines += "BEGIN:VCARD"
        lines += "VERSION:3.0"
        lines += "N:${TextUtils.escapeVText(c.lastName)};${TextUtils.escapeVText(c.firstName)};;;"
        val full = listOf(c.firstName, c.lastName).filter { it.isNotBlank() }.joinToString(" ").ifBlank { c.organization }
        lines += "FN:${TextUtils.escapeVText(full)}"
        if (c.organization.isNotBlank()) lines += "ORG:${TextUtils.escapeVText(c.organization)}"
        if (c.jobTitle.isNotBlank()) lines += "TITLE:${TextUtils.escapeVText(c.jobTitle)}"
        if (c.phone.isNotBlank()) lines += "TEL:${TextUtils.normalizePhone(c.phone)}"
        if (c.email.isNotBlank()) lines += "EMAIL:${c.email.trim()}"
        if (c.website.isNotBlank()) lines += "URL:${c.website.trim()}"
        if (c.address.isNotBlank()) lines += "ADR:;;${TextUtils.escapeVText(c.address)};;;;"
        if (c.note.isNotBlank()) lines += "NOTE:${TextUtils.escapeVText(c.note)}"
        lines += "END:VCARD"
        return lines.joinToString("\n")
    }

    private fun encodeBusiness(b: QrPayload.Business): String {
        val lines = ArrayList<String>()
        lines += "BEGIN:VCARD"
        lines += "VERSION:3.0"
        lines += "N:;;;;"
        lines += "FN:${TextUtils.escapeVText(b.name)}"
        lines += "ORG:${TextUtils.escapeVText(b.name)}"
        if (b.category.isNotBlank()) lines += "CATEGORIES:${TextUtils.escapeVText(b.category)}"
        if (b.phone.isNotBlank()) lines += "TEL:${TextUtils.normalizePhone(b.phone)}"
        if (b.email.isNotBlank()) lines += "EMAIL:${b.email.trim()}"
        if (b.website.isNotBlank()) lines += "URL:${b.website.trim()}"
        if (b.address.isNotBlank()) lines += "ADR:;;${TextUtils.escapeVText(b.address)};;;;"
        if (b.hours.isNotBlank()) lines += "NOTE:Hours: ${TextUtils.escapeVText(b.hours)}"
        lines += "END:VCARD"
        return lines.joinToString("\n")
    }

    private fun encodeEmail(e: QrPayload.Email): String {
        val params = ArrayList<String>()
        if (e.subject.isNotEmpty()) params += "subject=" + TextUtils.percentEncode(e.subject)
        if (e.body.isNotEmpty()) params += "body=" + TextUtils.percentEncode(e.body)
        val query = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        return "mailto:" + TextUtils.percentEncode(e.to.trim()) + query
    }

    private fun encodeSms(s: QrPayload.Sms): String {
        val number = TextUtils.normalizePhone(s.number)
        return if (s.message.isEmpty()) "smsto:$number" else "smsto:$number:${s.message}"
    }

    private fun encodeEvent(e: QrPayload.CalendarEvent): String {
        val lines = ArrayList<String>()
        lines += "BEGIN:VEVENT"
        lines += "SUMMARY:${TextUtils.escapeVText(e.title)}"
        if (e.allDay) {
            // iCalendar all-day DTEND is exclusive; the app's end date is inclusive.
            lines += "DTSTART;VALUE=DATE:${LocalDate.from(e.start).format(ICAL_DATE)}"
            lines += "DTEND;VALUE=DATE:${LocalDate.from(e.end).plusDays(1).format(ICAL_DATE)}"
        } else {
            lines += "DTSTART:${e.start.format(ICAL_DATE_TIME)}"
            lines += "DTEND:${e.end.format(ICAL_DATE_TIME)}"
        }
        if (e.location.isNotBlank()) lines += "LOCATION:${TextUtils.escapeVText(e.location)}"
        if (e.description.isNotBlank()) lines += "DESCRIPTION:${TextUtils.escapeVText(e.description)}"
        lines += "END:VEVENT"
        return lines.joinToString("\n")
    }

    private fun encodeGeo(g: QrPayload.Geo): String {
        val base = "geo:" + fmt(g.latitude) + "," + fmt(g.longitude)
        return if (g.label.isBlank()) base else base + "?q=" + TextUtils.percentEncode(g.label.trim())
    }

    private fun fmt(d: Double): String = String.format(Locale.ROOT, "%.6f", d)

    private fun encodeProduct(p: QrPayload.Product): String {
        val lines = ArrayList<String>()
        lines += "PRODUCT"
        fun add(label: String, v: String) { if (v.isNotBlank()) lines += "$label: ${TextUtils.singleLine(v)}" }
        add("Name", p.name); add("Brand", p.brand); add("GTIN", p.gtin); add("SKU", p.sku)
        add("Price", p.price); add("URL", p.url); add("Description", p.description)
        return lines.joinToString("\n")
    }
}
