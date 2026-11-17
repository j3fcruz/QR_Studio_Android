package com.patronhubdevs.qrstudio.domain.payload

import java.time.LocalDateTime

/** Every kind of content the app can generate or recognise. */
enum class PayloadType(val label: String) {
    TEXT("Text"),
    URL("URL"),
    WIFI("Wi-Fi"),
    CONTACT("Contact"),
    EMAIL("Email"),
    SMS("SMS"),
    PHONE("Phone"),
    CALENDAR("Event"),
    GEO("Location"),
    PRODUCT("Product"),
    BUSINESS("Business"),
}

enum class WifiSecurity(val label: String) {
    WPA("WPA/WPA2"),
    WPA3("WPA3"),
    WEP("WEP"),
    NONE("None"),
}

enum class ErrorCorrectionLevel(val label: String, val recoveryPercent: Int) {
    L("Low", 7),
    M("Medium", 15),
    Q("Quartile", 25),
    H("High", 30),
}

/**
 * Typed QR payloads. Optional string fields use "" for "absent" so UI state stays simple.
 * Instances are plain data: use [PayloadFactory] to build validated ones and [PayloadEncoder] to serialise them.
 */
sealed interface QrPayload {
    val type: PayloadType

    data class Text(val text: String) : QrPayload {
        override val type get() = PayloadType.TEXT
    }

    data class Url(val url: String) : QrPayload {
        override val type get() = PayloadType.URL
    }

    data class Wifi(
        val ssid: String,
        val password: String,
        val security: WifiSecurity,
        val hidden: Boolean,
    ) : QrPayload {
        override val type get() = PayloadType.WIFI
    }

    data class Contact(
        val firstName: String = "",
        val lastName: String = "",
        val organization: String = "",
        val jobTitle: String = "",
        val phone: String = "",
        val email: String = "",
        val website: String = "",
        val address: String = "",
        val note: String = "",
    ) : QrPayload {
        override val type get() = PayloadType.CONTACT
    }

    data class Email(val to: String, val subject: String = "", val body: String = "") : QrPayload {
        override val type get() = PayloadType.EMAIL
    }

    data class Sms(val number: String, val message: String = "") : QrPayload {
        override val type get() = PayloadType.SMS
    }

    data class Phone(val number: String) : QrPayload {
        override val type get() = PayloadType.PHONE
    }

    data class CalendarEvent(
        val title: String,
        val start: LocalDateTime,
        val end: LocalDateTime,
        val allDay: Boolean = false,
        val location: String = "",
        val description: String = "",
    ) : QrPayload {
        override val type get() = PayloadType.CALENDAR
    }

    data class Geo(val latitude: Double, val longitude: Double, val label: String = "") : QrPayload {
        override val type get() = PayloadType.GEO
    }

    data class Product(
        val name: String,
        val brand: String = "",
        val gtin: String = "",
        val sku: String = "",
        val price: String = "",
        val url: String = "",
        val description: String = "",
    ) : QrPayload {
        override val type get() = PayloadType.PRODUCT
    }

    /** Business details; encoded as a vCard (ORG = business name) so phones can import it. */
    data class Business(
        val name: String,
        val category: String = "",
        val phone: String = "",
        val email: String = "",
        val website: String = "",
        val address: String = "",
        val hours: String = "",
    ) : QrPayload {
        override val type get() = PayloadType.BUSINESS
    }

    /**
     * Content that starts like a structured format but is not valid (e.g. `WIFI:` without an SSID).
     * Never executed or acted upon; shown as raw text with the [reason].
     */
    data class Malformed(val claimedType: PayloadType, val raw: String, val reason: String) : QrPayload {
        override val type get() = claimedType
    }
}
