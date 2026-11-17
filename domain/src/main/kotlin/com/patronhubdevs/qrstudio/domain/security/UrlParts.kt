package com.patronhubdevs.qrstudio.domain.security

import java.util.Locale

/** A deliberately lenient URL split. `java.net.URI` rejects many real-world QR payloads, so we parse by hand. */
data class UrlParts(
    val scheme: String,
    val hasAuthority: Boolean,
    val userInfo: String?,
    val host: String,
    val port: Int?,
    val portText: String?,
    val rest: String,
)

object UrlParser {
    private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*$")

    /** Returns null when [input] has no syntactically valid scheme. Never throws. */
    fun parse(input: String): UrlParts? {
        val s = input.trim()
        val colon = s.indexOf(':')
        if (colon <= 0) return null
        val scheme = s.substring(0, colon)
        if (!SCHEME.matches(scheme)) return null
        val after = s.substring(colon + 1)
        val lowerScheme = scheme.lowercase(Locale.ROOT)
        if (!after.startsWith("//")) return UrlParts(lowerScheme, false, null, "", null, null, after)

        val web = lowerScheme == "http" || lowerScheme == "https"
        val terminators = if (web) charArrayOf('/', '?', '#', '\\') else charArrayOf('/', '?', '#')
        val authEnd = after.indexOfAny(terminators, 2).let { if (it < 0) after.length else it }
        val authority = after.substring(2, authEnd)
        val rest = after.substring(authEnd)
        val at = authority.lastIndexOf('@')
        val userInfo = if (at >= 0) authority.substring(0, at) else null
        val hostPort = if (at >= 0) authority.substring(at + 1) else authority

        var host: String
        var portText: String? = null
        if (hostPort.startsWith("[")) {
            val close = hostPort.indexOf(']')
            if (close < 0) host = hostPort else {
                host = hostPort.substring(0, close + 1)
                val tail = hostPort.substring(close + 1)
                if (tail.startsWith(":")) portText = tail.substring(1)
            }
        } else {
            val c = hostPort.lastIndexOf(':')
            if (c >= 0) { host = hostPort.substring(0, c); portText = hostPort.substring(c + 1) } else host = hostPort
        }
        host = host.lowercase(Locale.ROOT).trimEnd('.')
        val port = portText?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) && it.length <= 5 }?.toIntOrNull()
        return UrlParts(lowerScheme, true, userInfo, host, port, portText, rest)
    }
}
