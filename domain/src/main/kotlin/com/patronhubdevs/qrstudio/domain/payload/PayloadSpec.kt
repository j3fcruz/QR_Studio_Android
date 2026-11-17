package com.patronhubdevs.qrstudio.domain.payload

enum class FieldKind { TEXT, MULTILINE, DECIMAL, EMAIL, PHONE, URL, PASSWORD, DATETIME, CHOICE, BOOLEAN }

data class FieldSpec(
    val key: String,
    val label: String,
    val kind: FieldKind = FieldKind.TEXT,
    val required: Boolean = false,
    val maxLength: Int = 256,
    val options: List<Pair<String, String>> = emptyList(), // value to label, for CHOICE
    val hint: String = "",
)

object Fields {
    const val TEXT = "text"; const val URL = "url"
    const val SSID = "ssid"; const val PASSWORD = "password"; const val SECURITY = "security"; const val HIDDEN = "hidden"
    const val FIRST = "first"; const val LAST = "last"; const val ORG = "org"; const val TITLE = "title"
    const val PHONE = "phone"; const val EMAIL = "email"; const val WEBSITE = "website"; const val ADDRESS = "address"; const val NOTE = "note"
    const val TO = "to"; const val SUBJECT = "subject"; const val BODY = "body"
    const val NUMBER = "number"; const val MESSAGE = "message"
    const val EVENT_TITLE = "eventTitle"; const val START = "start"; const val END = "end"; const val ALL_DAY = "allDay"
    const val LOCATION = "location"; const val DESCRIPTION = "description"
    const val LAT = "lat"; const val LON = "lon"; const val LABEL = "label"
    const val NAME = "name"; const val BRAND = "brand"; const val GTIN = "gtin"; const val SKU = "sku"; const val PRICE = "price"
    const val CATEGORY = "category"; const val HOURS = "hours"
}

object Limits {
    /** Conservative cap; the true limit (about 2,950 bytes at level L) is enforced by the QR encoder. */
    const val MAX_TEXT = 2000
}

/** Describes which input fields each payload type needs, so the UI can render forms generically. */
object PayloadSpec {
    const val DATE_TIME_HINT = "yyyy-MM-dd HH:mm"

    fun fields(type: PayloadType): List<FieldSpec> = when (type) {
        PayloadType.TEXT -> listOf(FieldSpec(Fields.TEXT, "Text", FieldKind.MULTILINE, required = true, maxLength = Limits.MAX_TEXT))
        PayloadType.URL -> listOf(FieldSpec(Fields.URL, "Web address", FieldKind.URL, required = true, maxLength = Limits.MAX_TEXT, hint = "https://example.com"))
        PayloadType.WIFI -> listOf(
            FieldSpec(Fields.SSID, "Network name (SSID)", required = true, maxLength = 32),
            FieldSpec(Fields.SECURITY, "Security", FieldKind.CHOICE, options = WifiSecurity.values().map { it.name to it.label }),
            FieldSpec(Fields.PASSWORD, "Password", FieldKind.PASSWORD, maxLength = 63),
            FieldSpec(Fields.HIDDEN, "Hidden network", FieldKind.BOOLEAN),
        )
        PayloadType.CONTACT -> listOf(
            FieldSpec(Fields.FIRST, "First name"), FieldSpec(Fields.LAST, "Last name"),
            FieldSpec(Fields.ORG, "Organization"), FieldSpec(Fields.TITLE, "Job title"),
            FieldSpec(Fields.PHONE, "Phone", FieldKind.PHONE, maxLength = 32), FieldSpec(Fields.EMAIL, "Email", FieldKind.EMAIL),
            FieldSpec(Fields.WEBSITE, "Website", FieldKind.URL), FieldSpec(Fields.ADDRESS, "Address", maxLength = 300),
            FieldSpec(Fields.NOTE, "Note", FieldKind.MULTILINE, maxLength = 500),
        )
        PayloadType.EMAIL -> listOf(
            FieldSpec(Fields.TO, "To", FieldKind.EMAIL, required = true),
            FieldSpec(Fields.SUBJECT, "Subject", maxLength = 200),
            FieldSpec(Fields.BODY, "Message", FieldKind.MULTILINE, maxLength = 1000),
        )
        PayloadType.SMS -> listOf(
            FieldSpec(Fields.NUMBER, "Phone number", FieldKind.PHONE, required = true, maxLength = 32),
            FieldSpec(Fields.MESSAGE, "Message", FieldKind.MULTILINE, maxLength = 500),
        )
        PayloadType.PHONE -> listOf(FieldSpec(Fields.NUMBER, "Phone number", FieldKind.PHONE, required = true, maxLength = 32))
        PayloadType.CALENDAR -> listOf(
            FieldSpec(Fields.EVENT_TITLE, "Title", required = true, maxLength = 200),
            FieldSpec(Fields.ALL_DAY, "All-day event", FieldKind.BOOLEAN),
            FieldSpec(Fields.START, "Starts", FieldKind.DATETIME, required = true, hint = DATE_TIME_HINT),
            FieldSpec(Fields.END, "Ends", FieldKind.DATETIME, required = true, hint = DATE_TIME_HINT),
            FieldSpec(Fields.LOCATION, "Location", maxLength = 200),
            FieldSpec(Fields.DESCRIPTION, "Description", FieldKind.MULTILINE, maxLength = 500),
        )
        PayloadType.GEO -> listOf(
            FieldSpec(Fields.LAT, "Latitude", FieldKind.DECIMAL, required = true, maxLength = 20, hint = "48.858844"),
            FieldSpec(Fields.LON, "Longitude", FieldKind.DECIMAL, required = true, maxLength = 20, hint = "2.294351"),
            FieldSpec(Fields.LABEL, "Label (optional)", maxLength = 100),
        )
        PayloadType.PRODUCT -> listOf(
            FieldSpec(Fields.NAME, "Product name", required = true), FieldSpec(Fields.BRAND, "Brand"),
            FieldSpec(Fields.GTIN, "GTIN / barcode number", FieldKind.DECIMAL, maxLength = 14),
            FieldSpec(Fields.SKU, "SKU", maxLength = 64), FieldSpec(Fields.PRICE, "Price", maxLength = 32),
            FieldSpec(Fields.URL, "Product page", FieldKind.URL, maxLength = 500),
            FieldSpec(Fields.DESCRIPTION, "Description", FieldKind.MULTILINE, maxLength = 500),
        )
        PayloadType.BUSINESS -> listOf(
            FieldSpec(Fields.NAME, "Business name", required = true), FieldSpec(Fields.CATEGORY, "Category"),
            FieldSpec(Fields.PHONE, "Phone", FieldKind.PHONE, maxLength = 32), FieldSpec(Fields.EMAIL, "Email", FieldKind.EMAIL),
            FieldSpec(Fields.WEBSITE, "Website", FieldKind.URL), FieldSpec(Fields.ADDRESS, "Address", maxLength = 300),
            FieldSpec(Fields.HOURS, "Opening hours", FieldKind.MULTILINE, maxLength = 300),
        )
    }
}
