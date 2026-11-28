package com.patronhubdevs.qrstudio.domain.shield

import com.patronhubdevs.qrstudio.domain.security.UrlParser
import java.net.IDN
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** A URL split, cleaned and canonicalised for analysis and lookups. Never opened or fetched. */
data class NormalizedUrl(
    val original: String,
    val valid: Boolean,
    val isWeb: Boolean,
    val scheme: String,
    /** ASCII (punycode) host, lowercase; IPv4 in dotted form. */
    val host: String,
    /** Host decoded for display (IDN shown as Unicode). */
    val displayHost: String,
    val port: Int?,
    val path: String,
    val query: String?,
    val userInfo: String?,
    /** scheme://host[:port]/path[?query]: no credentials, no fragment, canonical encoding. Empty when invalid. */
    val canonical: String,
    val issues: Set<String>,
    val assumedScheme: Boolean,
) {
    /** Keys under which a threat list may know this address: canonical, the other scheme, and the path without a trailing slash. */
    fun lookupKeys(): List<String> {
        if (canonical.isEmpty() || !isWeb) return emptyList()
        val keys = LinkedHashSet<String>()
        keys += canonical
        val other = if (scheme == "https") "http" else "https"
        keys += canonical.replaceFirst("$scheme://", "$other://")
        if (path.length > 1) for (base in keys.toList()) keys += UrlNormalizer.toggleTrailingSlash(base)
        return keys.toList()
    }
}

object UrlNormalizer {
    const val ISSUE_ASSUMED_SCHEME = "ASSUMED_SCHEME"
    const val ISSUE_CONTROL_CHARS = "CONTROL_CHARS"
    const val ISSUE_PERCENT_HOST = "PERCENT_ENCODED_HOST"
    const val ISSUE_OBFUSCATED_IP = "OBFUSCATED_IP"
    const val ISSUE_BAD_HOST = "BAD_HOST"
    const val ISSUE_BAD_PORT = "BAD_PORT"
    const val ISSUE_NO_SCHEME = "NO_SCHEME"
    const val ISSUE_TOO_LONG = "TOO_LONG"

    private const val MAX_LENGTH = 8192
    private val HOSTLIKE = Regex("^[^\\s/?#:@]+\\.[^\\s/?#:@]+([:/?#].*)?$")

    fun normalize(raw: String): NormalizedUrl {
        val issues = LinkedHashSet<String>()
        if (raw.length > MAX_LENGTH) { issues += ISSUE_TOO_LONG; return invalid(raw, issues) }
        // Browsers drop tabs and line breaks inside URLs; other control characters are suspicious in themselves.
        if (raw.trim().any { it.isISOControl() && it != '\t' && it != '\n' && it != '\r' }) issues += ISSUE_CONTROL_CHARS
        val cleaned = raw.trim().filter { it != '\t' && it != '\n' && it != '\r' }
        if (cleaned.isEmpty()) return invalid(raw, issues + ISSUE_NO_SCHEME)

        var text = cleaned
        var assumed = false
        if (UrlParser.parse(text) == null || Regex("^[^/?#:]+:\\d+([/?#].*)?$").matches(text)) {
            if (HOSTLIKE.matches(text) || Regex("^[^/?#:]+:\\d+([/?#].*)?$").matches(text)) { text = "https://$text"; assumed = true; issues += ISSUE_ASSUMED_SCHEME }
        }
        val parts = UrlParser.parse(text) ?: return invalid(raw, issues + ISSUE_NO_SCHEME)
        val web = parts.scheme == "http" || parts.scheme == "https"
        if (!web) {
            return NormalizedUrl(raw, valid = true, isWeb = false, scheme = parts.scheme, host = parts.host, displayHost = parts.host, port = parts.port, path = "", query = null,
                userInfo = parts.userInfo, canonical = "", issues = issues, assumedScheme = assumed)
        }
        if (!parts.hasAuthority || parts.host.isEmpty()) return invalid(raw, issues + ISSUE_BAD_HOST, scheme = parts.scheme)

        // host
        var host = parts.host
        var decodedHost = host
        repeat(3) { if (decodedHost.contains('%')) decodedHost = percentDecode(decodedHost) }
        if (decodedHost != host) { issues += ISSUE_PERCENT_HOST; host = decodedHost.lowercase().trimEnd('.') }
        var display = host
        val ip = parseIpv4(host)
        if (ip != null) {
            val dotted = ip.joinToString(".")
            if (dotted != host) issues += ISSUE_OBFUSCATED_IP
            host = dotted; display = dotted
        } else if (!host.startsWith("[")) {
            try {
                if (host.any { it.code > 127 }) host = IDN.toASCII(host, IDN.ALLOW_UNASSIGNED).lowercase()
                display = if (host.split('.').any { it.startsWith("xn--") }) IDN.toUnicode(host, IDN.ALLOW_UNASSIGNED) else host
            } catch (e: IllegalArgumentException) {
                return invalid(raw, issues + ISSUE_BAD_HOST, scheme = parts.scheme)
            }
            if (!Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*$").matches(host) && !host.contains('_')) issues += ISSUE_BAD_HOST
        }

        // port
        var port = parts.port
        if (parts.portText != null && port == null) issues += ISSUE_BAD_PORT
        if (port != null && (port !in 1..65535 || (parts.scheme == "http" && port == 80) || (parts.scheme == "https" && port == 443))) {
            if (port !in 1..65535) issues += ISSUE_BAD_PORT
            port = null
        }

        // path and query (fragment dropped)
        var rest = parts.rest
        val hash = rest.indexOf('#'); if (hash >= 0) rest = rest.substring(0, hash)
        val q = rest.indexOf('?')
        var path = if (q >= 0) rest.substring(0, q) else rest
        val query = if (q >= 0) rest.substring(q + 1) else null
        path = canonicalPath(path)
        val canonicalQuery = query?.let { reencode(fullyDecode(it)) }
        val canonical = buildString {
            append(parts.scheme).append("://").append(host)
            if (port != null) append(':').append(port)
            append(path)
            if (canonicalQuery != null) append('?').append(canonicalQuery)
        }
        return NormalizedUrl(raw, valid = ISSUE_BAD_HOST !in issues && ISSUE_BAD_PORT !in issues, isWeb = true, scheme = parts.scheme, host = host, displayHost = display, port = port,
            path = path, query = canonicalQuery, userInfo = parts.userInfo, canonical = canonical, issues = issues, assumedScheme = assumed)
    }

    private fun invalid(raw: String, issues: Set<String>, scheme: String = "") =
        NormalizedUrl(raw, valid = false, isWeb = false, scheme = scheme, host = "", displayHost = "", port = null, path = "", query = null, userInfo = null, canonical = "", issues = issues, assumedScheme = false)

    /** inet_aton rules: 1-4 parts, each decimal, 0x-hex or 0-octal; the last part fills the remaining bytes. Null when not an IPv4 address. */
    fun parseIpv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size !in 1..4 || parts.any { it.isEmpty() }) return null
        val nums = LongArray(parts.size)
        for ((i, p) in parts.withIndex()) {
            val v = try {
                when {
                    p.startsWith("0x") || p.startsWith("0X") -> if (p.length == 2) null else p.substring(2).toLong(16)
                    p.length > 1 && p.startsWith("0") -> p.toLong(8)
                    else -> if (p.all { it in '0'..'9' }) p.toLong() else null
                }
            } catch (e: NumberFormatException) { null } ?: return null
            if (v < 0) return null
            nums[i] = v
        }
        for (i in 0 until nums.size - 1) if (nums[i] > 255) return null
        val last = nums.last()
        if (last > (1L shl (8 * (5 - nums.size))) - 1) return null
        var value = last
        for (i in 0 until nums.size - 1) value += nums[i] shl (8 * (3 - i))
        return intArrayOf(((value shr 24) and 255).toInt(), ((value shr 16) and 255).toInt(), ((value shr 8) and 255).toInt(), (value and 255).toInt())
    }

    private fun canonicalPath(raw: String): String {
        val decoded = fullyDecode(raw.ifEmpty { "/" })
        val out = ArrayList<String>()
        for (seg in decoded.split('/')) {
            when (seg) { "", "." -> Unit; ".." -> if (out.isNotEmpty()) out.removeAt(out.size - 1); else -> out += seg }
        }
        val trailing = decoded.endsWith("/") || decoded.endsWith("/.") || decoded.endsWith("/..")
        val joined = "/" + out.joinToString("/") + (if (trailing && out.isNotEmpty()) "/" else "")
        return reencode(joined)
    }

    private fun fullyDecode(s: String): String { var cur = s; repeat(5) { val next = percentDecode(cur); if (next == cur) return cur; cur = next }; return cur }

    private fun percentDecode(s: String): String {
        if (!s.contains('%')) return s
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length && hex(s[i + 1]) >= 0 && hex(s[i + 2]) >= 0) { bytes.write(hex(s[i + 1]) * 16 + hex(s[i + 2])); i += 3 }
            else { bytes.write(c.toString().toByteArray(StandardCharsets.UTF_8)); i++ }
        }
        return String(bytes.toByteArray(), StandardCharsets.UTF_8)
    }

    private fun hex(c: Char) = when (c) { in '0'..'9' -> c - '0'; in 'a'..'f' -> c - 'a' + 10; in 'A'..'F' -> c - 'A' + 10; else -> -1 }

    private fun reencode(s: String): String {
        val sb = StringBuilder()
        for (b in s.toByteArray(StandardCharsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            if (c <= 0x20 || c >= 0x7F || c == '%'.code || c == '#'.code) sb.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15]) else sb.append(c.toChar())
        }
        return sb.toString()
    }

    /** Adds a trailing slash to the path if it has none, removes it if it has one. The query is kept. */
    internal fun toggleTrailingSlash(canonical: String): String {
        val q = canonical.indexOf('?')
        val base = if (q >= 0) canonical.substring(0, q) else canonical
        val tail = if (q >= 0) canonical.substring(q) else ""
        return (if (base.endsWith("/")) base.dropLast(1) else "$base/") + tail
    }

    fun sha256Hex(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
