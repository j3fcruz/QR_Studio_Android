package com.patronhubdevs.qrstudio.domain.payload

import com.patronhubdevs.qrstudio.domain.security.UrlParser
import java.time.LocalDate

data class ValidationIssue(val field: String, val message: String)

/** Validates typed payloads. Issues are keyed by [Fields] keys so forms can mark the offending input. */
object PayloadValidator {
    private val EMAIL = Regex("^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$")
    private val PHONE = Regex("^\\+?[0-9]{3,20}$")
    /** Letters are rejected up front: normalisation would otherwise silently strip them ("abc123" -> "123"). */
    private val PHONE_CHARS = Regex("^\\+?[0-9 ().\\-]+$")

    fun validate(p: QrPayload): List<ValidationIssue> {
        val out = ArrayList<ValidationIssue>()
        fun text(field: String, label: String, v: String, multiline: Boolean = false, max: Int = 256) {
            if (TextUtils.hasControlChars(v, allowNewlines = multiline)) out += ValidationIssue(field, "$label contains control characters.")
            if (v.length > max) out += ValidationIssue(field, "$label is too long (max $max characters).")
        }
        fun required(field: String, label: String, v: String) { if (v.isBlank()) out += ValidationIssue(field, "$label is required.") }
        fun email(field: String, v: String) { if (v.isNotBlank() && !EMAIL.matches(v.trim())) out += ValidationIssue(field, "Enter a valid email address.") }
        fun phone(field: String, v: String) {
            if (v.isNotBlank() && !(PHONE_CHARS.matches(v.trim()) && PHONE.matches(TextUtils.normalizePhone(v)))) out += ValidationIssue(field, "Enter a valid phone number (3–20 digits, optional leading +).")
        }
        fun web(field: String, v: String) {
            if (v.isBlank()) return
            val n = PayloadEncoder.normalizeUrl(v)
            val parts = UrlParser.parse(n)
            when {
                n.any { it.isWhitespace() || it.isISOControl() } -> out += ValidationIssue(field, "Web addresses cannot contain spaces.")
                parts == null || (parts.scheme != "http" && parts.scheme != "https") ->
                    out += ValidationIssue(field, "Only http:// and https:// addresses can be created. Use the Text type for other content.")
                parts.host.isEmpty() -> out += ValidationIssue(field, "The web address has no host name.")
                n.length > Limits.MAX_TEXT -> out += ValidationIssue(field, "The web address is too long.")
            }
        }

        when (p) {
            is QrPayload.Text -> {
                required(Fields.TEXT, "Text", p.text); text(Fields.TEXT, "Text", p.text, multiline = true, max = Limits.MAX_TEXT)
            }
            is QrPayload.Url -> { required(Fields.URL, "Web address", p.url); web(Fields.URL, p.url) }
            is QrPayload.Wifi -> {
                required(Fields.SSID, "Network name", p.ssid); text(Fields.SSID, "Network name", p.ssid, max = 64)
                if (p.ssid.toByteArray(Charsets.UTF_8).size > 32) out += ValidationIssue(Fields.SSID, "A Wi-Fi name can be at most 32 bytes.")
                when (p.security) {
                    WifiSecurity.WPA, WifiSecurity.WPA3 ->
                        if (p.password.length !in 8..63) out += ValidationIssue(Fields.PASSWORD, "WPA passwords must be 8–63 characters.")
                    WifiSecurity.WEP ->
                        if (p.password.length !in setOf(5, 10, 13, 26)) out += ValidationIssue(Fields.PASSWORD, "WEP keys must be 5, 10, 13 or 26 characters.")
                    WifiSecurity.NONE -> Unit
                }
                text(Fields.PASSWORD, "Password", p.password)
            }
            is QrPayload.Contact -> {
                if (listOf(p.firstName, p.lastName, p.organization, p.phone, p.email).all { it.isBlank() }) {
                    out += ValidationIssue(Fields.FIRST, "Enter at least a name, organization, phone or email.")
                }
                text(Fields.FIRST, "First name", p.firstName); text(Fields.LAST, "Last name", p.lastName)
                text(Fields.ORG, "Organization", p.organization); text(Fields.TITLE, "Job title", p.jobTitle)
                text(Fields.ADDRESS, "Address", p.address, max = 300); text(Fields.NOTE, "Note", p.note, multiline = true, max = 500)
                phone(Fields.PHONE, p.phone); email(Fields.EMAIL, p.email); web(Fields.WEBSITE, p.website)
            }
            is QrPayload.Email -> {
                required(Fields.TO, "Recipient", p.to); email(Fields.TO, p.to)
                text(Fields.SUBJECT, "Subject", p.subject, max = 200); text(Fields.BODY, "Message", p.body, multiline = true, max = 1000)
            }
            is QrPayload.Sms -> {
                required(Fields.NUMBER, "Phone number", p.number); phone(Fields.NUMBER, p.number)
                text(Fields.MESSAGE, "Message", p.message, multiline = true, max = 500)
            }
            is QrPayload.Phone -> { required(Fields.NUMBER, "Phone number", p.number); phone(Fields.NUMBER, p.number) }
            is QrPayload.CalendarEvent -> {
                required(Fields.EVENT_TITLE, "Title", p.title); text(Fields.EVENT_TITLE, "Title", p.title, max = 200)
                if (p.allDay) {
                    if (LocalDate.from(p.end).isBefore(LocalDate.from(p.start))) out += ValidationIssue(Fields.END, "The end date must not be before the start date.")
                } else if (!p.end.isAfter(p.start)) out += ValidationIssue(Fields.END, "The end must be after the start.")
                text(Fields.LOCATION, "Location", p.location, max = 200); text(Fields.DESCRIPTION, "Description", p.description, multiline = true, max = 500)
            }
            is QrPayload.Geo -> {
                if (!p.latitude.isFinite() || p.latitude !in -90.0..90.0) out += ValidationIssue(Fields.LAT, "Latitude must be between -90 and 90.")
                if (!p.longitude.isFinite() || p.longitude !in -180.0..180.0) out += ValidationIssue(Fields.LON, "Longitude must be between -180 and 180.")
                text(Fields.LABEL, "Label", p.label, max = 100)
            }
            is QrPayload.Product -> {
                required(Fields.NAME, "Product name", p.name); text(Fields.NAME, "Product name", p.name)
                text(Fields.BRAND, "Brand", p.brand); text(Fields.SKU, "SKU", p.sku, max = 64); text(Fields.PRICE, "Price", p.price, max = 32)
                text(Fields.DESCRIPTION, "Description", p.description, multiline = true, max = 500)
                if (p.gtin.isNotBlank() && !isValidGtin(p.gtin.trim())) out += ValidationIssue(Fields.GTIN, "The GTIN must be 8, 12, 13 or 14 digits with a valid check digit.")
                web(Fields.URL, p.url)
            }
            is QrPayload.Business -> {
                required(Fields.NAME, "Business name", p.name); text(Fields.NAME, "Business name", p.name)
                text(Fields.CATEGORY, "Category", p.category); text(Fields.ADDRESS, "Address", p.address, max = 300)
                text(Fields.HOURS, "Opening hours", p.hours, multiline = true, max = 300)
                phone(Fields.PHONE, p.phone); email(Fields.EMAIL, p.email); web(Fields.WEBSITE, p.website)
            }
            is QrPayload.Malformed -> out += ValidationIssue(Fields.TEXT, "Malformed content cannot be regenerated: ${p.reason}")
        }
        return out
    }

    /** GS1 mod-10 check-digit validation for GTIN-8/12/13/14. */
    fun isValidGtin(s: String): Boolean {
        if (s.length !in setOf(8, 12, 13, 14) || !s.all { it in '0'..'9' }) return false
        val digits = s.map { it - '0' }
        val body = digits.dropLast(1).reversed()
        val sum = body.withIndex().sumOf { (i, d) -> if (i % 2 == 0) d * 3 else d }
        return (10 - sum % 10) % 10 == digits.last()
    }
}
