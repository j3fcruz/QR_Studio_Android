package com.patronhubdevs.qrstudio.domain.privacy

import com.patronhubdevs.qrstudio.domain.crypto.ContentTokens
import com.patronhubdevs.qrstudio.domain.payload.PayloadFactory
import com.patronhubdevs.qrstudio.domain.payload.PayloadParser
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.payload.WifiSecurity
import com.patronhubdevs.qrstudio.domain.security.UrlParser

enum class SensitiveReason(val label: String) {
    WIFI_PASSWORD("a Wi-Fi password"),
    UNPARSEABLE_WIFI("a Wi-Fi code that may contain a password"),
    OTP_SECRET("a one-time-password secret"),
    PAYMENT("a payment or crypto-wallet request"),
    CREDENTIAL_IN_URL("login details inside a link"),
    SECRET_PARAMETER("a token or secret inside a link"),
    RESERVED_PREFIX("text that imitates the app's encrypted-storage marker"),
}

data class Sensitivity(val reasons: List<SensitiveReason>) {
    val isSensitive: Boolean get() = reasons.isNotEmpty()
    fun describe(): String = reasons.joinToString(", ") { it.label }
    companion object { val NONE = Sensitivity(emptyList()) }
}

/**
 * Decides whether scanned or generated content must never be stored in plaintext and never saved without an explicit user choice.
 * Conservative on purpose: a false positive only costs one extra tap, a false negative stores a secret.
 */
object SensitivityClassifier {
    private val PAYMENT_SCHEMES = setOf("bitcoin", "ethereum", "litecoin", "monero", "lightning", "upi", "wc")
    private val SECRET_PARAMS = setOf(
        "secret", "client_secret", "token", "access_token", "id_token", "refresh_token", "password", "passwd", "pwd",
        "apikey", "api_key", "auth", "authorization", "session", "sessionid", "otp",
    )
    private const val MASK = "••••"
    private val USERINFO = Regex("(://)([^/@:\\s]+):[^/@\\s]*@")
    private val PARAM = Regex("(?i)([?&;#](?:" + SECRET_PARAMS.joinToString("|") + ")=)[^&#;\\s]*")
    private val WIFI_P = Regex("(?i)((?:^|;)P:)((?:\\\\.|[^;\\\\])*)")

    fun classify(raw: String, payload: QrPayload? = null): Sensitivity {
        val reasons = LinkedHashSet<SensitiveReason>()
        val t = raw.trimStart()
        val p = payload ?: PayloadParser.parse(raw)
        val parts = UrlParser.parse(t)

        if (parts?.scheme == "otpauth" || parts?.scheme == "otpauth-migration") reasons += SensitiveReason.OTP_SECRET
        if (parts != null && parts.scheme in PAYMENT_SCHEMES) reasons += SensitiveReason.PAYMENT
        if (t.startsWith(ContentTokens.PREFIX, ignoreCase = true)) reasons += SensitiveReason.RESERVED_PREFIX
        if (p is QrPayload.Wifi && p.security != WifiSecurity.NONE && p.password.isNotEmpty()) reasons += SensitiveReason.WIFI_PASSWORD
        if (p is QrPayload.Malformed && p.claimedType == PayloadType.WIFI) reasons += SensitiveReason.UNPARSEABLE_WIFI
        if (parts != null && parts.userInfo?.contains(':') == true) reasons += SensitiveReason.CREDENTIAL_IN_URL
        if (parts != null && parts.hasAuthority) {
            val query = t.substringAfter('?', "").substringBefore('#')
            for (pair in query.split('&')) {
                val eq = pair.indexOf('=')
                if (eq > 0 && pair.substring(0, eq).lowercase() in SECRET_PARAMS && eq < pair.length - 1) { reasons += SensitiveReason.SECRET_PARAMETER; break }
            }
        }
        return if (reasons.isEmpty()) Sensitivity.NONE else Sensitivity(reasons.toList())
    }

    /** Masks secret values for on-screen display; reveal is an explicit user action. Never used for storage. */
    fun redact(raw: String): String {
        var s = USERINFO.replace(raw) { "${it.groupValues[1]}${it.groupValues[2]}:$MASK@" }
        s = PARAM.replace(s) { it.groupValues[1] + MASK }
        if (s.trimStart().startsWith("WIFI:", ignoreCase = true)) s = WIFI_P.replace(s) { it.groupValues[1] + MASK }
        return s
    }

    /** A list title that cannot contain the secret (the default title for links and text is the raw content). */
    fun safeTitle(raw: String, payload: QrPayload): String {
        val s = classify(raw, payload)
        return when {
            !s.isSensitive -> PayloadFactory.defaultTitle(payload)
            SensitiveReason.OTP_SECRET in s.reasons -> "One-time-password code"
            SensitiveReason.PAYMENT in s.reasons -> "Payment request"
            payload is QrPayload.Wifi -> PayloadFactory.defaultTitle(payload) // "Wi-Fi: <network name>"; the password is not in the title
            SensitiveReason.UNPARSEABLE_WIFI in s.reasons -> "Wi-Fi code"
            else -> "Sensitive code"
        }
    }
}
