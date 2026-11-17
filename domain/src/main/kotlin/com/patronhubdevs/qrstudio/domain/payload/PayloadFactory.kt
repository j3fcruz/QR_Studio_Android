package com.patronhubdevs.qrstudio.domain.payload

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

sealed interface BuildResult {
    data class Valid(val payload: QrPayload) : BuildResult
    data class Invalid(val issues: List<ValidationIssue>) : BuildResult
}

/** Turns form input (key -> text) into validated typed payloads, and typed payloads back into form input. */
object PayloadFactory {
    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)
    private val DATE_TIME_T = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm", Locale.ROOT)

    fun build(type: PayloadType, values: Map<String, String>): BuildResult {
        val issues = ArrayList<ValidationIssue>()
        fun v(key: String): String = values[key].orEmpty()
        fun t(key: String): String = v(key).trim()
        fun flag(key: String): Boolean = v(key).equals("true", ignoreCase = true)
        for (spec in PayloadSpec.fields(type)) {
            if (spec.required && v(spec.key).isBlank()) issues += ValidationIssue(spec.key, "${spec.label} is required.")
        }

        val payload: QrPayload? = when (type) {
            PayloadType.TEXT -> QrPayload.Text(v(Fields.TEXT))
            PayloadType.URL -> QrPayload.Url(t(Fields.URL))
            PayloadType.WIFI -> QrPayload.Wifi(
                ssid = v(Fields.SSID),
                password = v(Fields.PASSWORD),
                security = WifiSecurity.values().firstOrNull { it.name == v(Fields.SECURITY) } ?: WifiSecurity.WPA,
                hidden = flag(Fields.HIDDEN),
            )
            PayloadType.CONTACT -> QrPayload.Contact(t(Fields.FIRST), t(Fields.LAST), t(Fields.ORG), t(Fields.TITLE),
                t(Fields.PHONE), t(Fields.EMAIL), t(Fields.WEBSITE), t(Fields.ADDRESS), v(Fields.NOTE).trim())
            PayloadType.EMAIL -> QrPayload.Email(t(Fields.TO), v(Fields.SUBJECT), v(Fields.BODY))
            PayloadType.SMS -> QrPayload.Sms(t(Fields.NUMBER), v(Fields.MESSAGE))
            PayloadType.PHONE -> QrPayload.Phone(t(Fields.NUMBER))
            PayloadType.CALENDAR -> {
                val allDay = flag(Fields.ALL_DAY)
                val start = parseDateTime(v(Fields.START), allDay)
                val end = parseDateTime(v(Fields.END), allDay)
                val fmt = if (allDay) "yyyy-MM-dd" else PayloadSpec.DATE_TIME_HINT
                if (start == null && v(Fields.START).isNotBlank()) issues += ValidationIssue(Fields.START, "Use the format $fmt.")
                if (end == null && v(Fields.END).isNotBlank()) issues += ValidationIssue(Fields.END, "Use the format $fmt.")
                if (start != null && end != null) QrPayload.CalendarEvent(t(Fields.EVENT_TITLE), start, end, allDay, t(Fields.LOCATION), v(Fields.DESCRIPTION).trim()) else null
            }
            PayloadType.GEO -> {
                val lat = t(Fields.LAT).replace(',', '.').toDoubleOrNull()
                val lon = t(Fields.LON).replace(',', '.').toDoubleOrNull()
                if (lat == null && t(Fields.LAT).isNotEmpty()) issues += ValidationIssue(Fields.LAT, "Latitude must be a number.")
                if (lon == null && t(Fields.LON).isNotEmpty()) issues += ValidationIssue(Fields.LON, "Longitude must be a number.")
                if (lat != null && lon != null) QrPayload.Geo(lat, lon, t(Fields.LABEL)) else null
            }
            PayloadType.PRODUCT -> QrPayload.Product(t(Fields.NAME), t(Fields.BRAND), t(Fields.GTIN), t(Fields.SKU), t(Fields.PRICE), t(Fields.URL), v(Fields.DESCRIPTION).trim())
            PayloadType.BUSINESS -> QrPayload.Business(t(Fields.NAME), t(Fields.CATEGORY), t(Fields.PHONE), t(Fields.EMAIL), t(Fields.WEBSITE), t(Fields.ADDRESS), v(Fields.HOURS).trim())
        }
        if (payload != null) {
            for (issue in PayloadValidator.validate(payload)) if (issues.none { it.field == issue.field }) issues += issue
        }
        return if (issues.isEmpty() && payload != null) BuildResult.Valid(payload) else BuildResult.Invalid(issues)
    }

    /** Inverse of [build]: field values to pre-fill the form when editing an existing payload. */
    fun fieldsOf(p: QrPayload): Map<String, String> = when (p) {
        is QrPayload.Text -> mapOf(Fields.TEXT to p.text)
        is QrPayload.Url -> mapOf(Fields.URL to p.url)
        is QrPayload.Wifi -> mapOf(Fields.SSID to p.ssid, Fields.PASSWORD to p.password, Fields.SECURITY to p.security.name, Fields.HIDDEN to p.hidden.toString())
        is QrPayload.Contact -> mapOf(Fields.FIRST to p.firstName, Fields.LAST to p.lastName, Fields.ORG to p.organization, Fields.TITLE to p.jobTitle,
            Fields.PHONE to p.phone, Fields.EMAIL to p.email, Fields.WEBSITE to p.website, Fields.ADDRESS to p.address, Fields.NOTE to p.note)
        is QrPayload.Email -> mapOf(Fields.TO to p.to, Fields.SUBJECT to p.subject, Fields.BODY to p.body)
        is QrPayload.Sms -> mapOf(Fields.NUMBER to p.number, Fields.MESSAGE to p.message)
        is QrPayload.Phone -> mapOf(Fields.NUMBER to p.number)
        is QrPayload.CalendarEvent -> mapOf(Fields.EVENT_TITLE to p.title, Fields.ALL_DAY to p.allDay.toString(),
            Fields.START to formatDateTime(p.start, p.allDay), Fields.END to formatDateTime(p.end, p.allDay),
            Fields.LOCATION to p.location, Fields.DESCRIPTION to p.description)
        is QrPayload.Geo -> mapOf(Fields.LAT to p.latitude.toString(), Fields.LON to p.longitude.toString(), Fields.LABEL to p.label)
        is QrPayload.Product -> mapOf(Fields.NAME to p.name, Fields.BRAND to p.brand, Fields.GTIN to p.gtin, Fields.SKU to p.sku,
            Fields.PRICE to p.price, Fields.URL to p.url, Fields.DESCRIPTION to p.description)
        is QrPayload.Business -> mapOf(Fields.NAME to p.name, Fields.CATEGORY to p.category, Fields.PHONE to p.phone, Fields.EMAIL to p.email,
            Fields.WEBSITE to p.website, Fields.ADDRESS to p.address, Fields.HOURS to p.hours)
        is QrPayload.Malformed -> mapOf(Fields.TEXT to p.raw)
    }

    /** The payload type whose form should open when editing [p]; malformed content falls back to plain text. */
    fun editableType(p: QrPayload): PayloadType = if (p is QrPayload.Malformed) PayloadType.TEXT else p.type

    fun formatDateTime(t: LocalDateTime, allDay: Boolean): String =
        if (allDay) LocalDate.from(t).toString() else t.format(DATE_TIME)

    fun parseDateTime(s: String, allDay: Boolean): LocalDateTime? {
        val x = s.trim()
        if (x.isEmpty()) return null
        return try {
            if (allDay) LocalDate.parse(x.take(10)).atStartOfDay()
            else if (x.contains('T')) LocalDateTime.parse(x, DATE_TIME_T) else LocalDateTime.parse(x, DATE_TIME)
        } catch (e: DateTimeParseException) { null }
    }

    /** Short human title used for library entries. */
    fun defaultTitle(p: QrPayload): String {
        fun cut(s: String) = TextUtils.singleLine(s).let { if (it.length > 60) it.take(57) + "…" else it }
        return when (p) {
            is QrPayload.Text -> cut(p.text)
            is QrPayload.Url -> cut(p.url)
            is QrPayload.Wifi -> "Wi-Fi: ${cut(p.ssid)}"
            is QrPayload.Contact -> "Contact: " + cut(listOf(p.firstName, p.lastName).filter { it.isNotBlank() }.joinToString(" ").ifBlank { p.organization.ifBlank { p.email.ifBlank { p.phone } } })
            is QrPayload.Email -> "Email: ${cut(p.to)}"
            is QrPayload.Sms -> "SMS: ${cut(p.number)}"
            is QrPayload.Phone -> "Phone: ${cut(p.number)}"
            is QrPayload.CalendarEvent -> "Event: ${cut(p.title)}"
            is QrPayload.Geo -> "Location: ${"%.4f".format(Locale.ROOT, p.latitude)}, ${"%.4f".format(Locale.ROOT, p.longitude)}"
            is QrPayload.Product -> "Product: ${cut(p.name)}"
            is QrPayload.Business -> "Business: ${cut(p.name)}"
            is QrPayload.Malformed -> cut(p.raw)
        }.ifBlank { p.type.label }
    }
}
