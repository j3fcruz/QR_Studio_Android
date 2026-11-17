package com.patronhubdevs.qrstudio.domain.security

import java.net.IDN
import java.util.Locale

enum class Severity { INFO, WARNING, DANGER }

enum class FindingKind {
    DANGEROUS_SCHEME, NON_WEB_SCHEME, INSECURE_HTTP, EMBEDDED_CREDENTIALS, IP_ADDRESS_HOST, OBFUSCATED_IP_HOST,
    LOCAL_ADDRESS, URL_SHORTENER, PUNYCODE_HOST, MIXED_SCRIPT_HOST, NON_ASCII_HOST, NONSTANDARD_PORT,
    EXCESSIVE_SUBDOMAINS, LONG_URL, CONTROL_OR_WHITESPACE, BACKSLASH, PERCENT_ENCODED_HOST, MALFORMED_URL, ASSUMED_SCHEME,
}

/** One heuristic observation. All findings produced by [UrlInspector] are heuristics, never verified threat intelligence. */
data class Finding(val kind: FindingKind, val severity: Severity, val message: String)

enum class RiskLevel { NO_HEURISTIC_FLAGS, CAUTION, HIGH_RISK }

data class UrlInspection(
    val input: String,
    val scheme: String,
    /** Host as an ASCII/punycode string (what the network will actually resolve). */
    val asciiHost: String,
    /** Host decoded for display; differs from [asciiHost] for punycode (IDN) hosts. */
    val displayHost: String,
    val findings: List<Finding>,
    val risk: RiskLevel,
    /** True only for http/https URLs with a host and no dangerous-scheme finding; the UI offers "Open" only then. */
    val canOpenInBrowser: Boolean,
) {
    companion object {
        const val DISCLAIMER =
            "These warnings are heuristics based only on the address text. They are not verified threat intelligence: " +
                "a link with no warnings can still be dangerous, and a flagged link can be harmless."
    }
}

object UrlInspector {
    private val DANGEROUS_SCHEMES = setOf("javascript", "vbscript", "data", "file", "blob", "intent", "content", "android-app")
    private val SHORTENERS = setOf(
        "bit.ly", "tinyurl.com", "t.co", "goo.gl", "ow.ly", "is.gd", "buff.ly", "rebrand.ly", "cutt.ly", "t.ly",
        "shorturl.at", "rb.gy", "tiny.cc", "lnkd.in", "s.id", "bl.ink", "v.gd", "bit.do", "clck.ru", "adf.ly", "qrco.de",
    )

    fun inspect(raw: String): UrlInspection {
        val findings = ArrayList<Finding>()
        fun add(kind: FindingKind, sev: Severity, msg: String) { findings += Finding(kind, sev, msg) }

        var input = raw.trim()
        if (input.startsWith("www.", ignoreCase = true)) {
            input = "https://$input"
            add(FindingKind.ASSUMED_SCHEME, Severity.INFO, "No scheme was present; https:// is assumed.")
        }
        if (raw.any { it.isWhitespace() || it.isISOControl() } && raw.trim().any { it.isWhitespace() || it.isISOControl() }) {
            add(FindingKind.CONTROL_OR_WHITESPACE, Severity.WARNING, "The address contains spaces or control characters, which are sometimes used to disguise links.")
        }
        if (input.length > 2000) add(FindingKind.LONG_URL, Severity.INFO, "The address is unusually long (${input.length} characters).")

        val parts = UrlParser.parse(input)
        if (parts == null) {
            add(FindingKind.MALFORMED_URL, Severity.WARNING, "This is not a valid web address (no recognisable scheme).")
            return UrlInspection(raw, "", "", "", findings, riskOf(findings), canOpenInBrowser = false)
        }

        val scheme = parts.scheme
        val web = scheme == "http" || scheme == "https"
        when {
            scheme in DANGEROUS_SCHEMES -> add(FindingKind.DANGEROUS_SCHEME, Severity.DANGER,
                "The '$scheme:' scheme can run code or read local data. It is never opened from a scan.")
            !web -> add(FindingKind.NON_WEB_SCHEME, Severity.WARNING,
                "This is not a web link: it uses the '$scheme:' scheme and would launch another app.")
            scheme == "http" -> add(FindingKind.INSECURE_HTTP, Severity.WARNING,
                "The link uses unencrypted http://; anyone on the network could read or alter the page.")
        }
        if (web && input.contains('\\')) add(FindingKind.BACKSLASH, Severity.WARNING,
            "The address contains a backslash, which browsers may treat as a slash and so change where it leads.")

        var asciiHost = parts.host
        var displayHost = parts.host
        if (web || parts.hasAuthority) {
            if (parts.host.isEmpty()) add(FindingKind.MALFORMED_URL, Severity.WARNING, "The address has no host name.")
            if (parts.userInfo != null) {
                val looksLikeHost = parts.userInfo.contains('.')
                add(FindingKind.EMBEDDED_CREDENTIALS, if (looksLikeHost) Severity.DANGER else Severity.WARNING,
                    if (looksLikeHost) "Text before '@' looks like a website name ('${parts.userInfo.take(60)}'), but the link really goes to '${parts.host}'."
                    else "The address embeds a user name or password before '@'.")
            }
            if (parts.host.contains('%')) add(FindingKind.PERCENT_ENCODED_HOST, Severity.WARNING, "The host name is percent-encoded, which is unusual and can hide the destination.")
            if (parts.portText != null && parts.port == null) {
                add(FindingKind.MALFORMED_URL, Severity.WARNING, "The port '${parts.portText.take(10)}' is not a valid number.")
            } else if (parts.port != null && web && parts.port != (if (scheme == "https") 443 else 80)) {
                add(FindingKind.NONSTANDARD_PORT, Severity.INFO, "The link uses a non-standard port (${parts.port}).")
            }
            if (parts.host.isNotEmpty()) {
                val h = inspectHost(parts.host, ::add)
                asciiHost = h.first; displayHost = h.second
            }
        }
        val canOpen = web && parts.host.isNotEmpty() && findings.none { it.kind == FindingKind.DANGEROUS_SCHEME }
        return UrlInspection(raw, scheme, asciiHost, displayHost, findings, riskOf(findings), canOpen)
    }

    private fun riskOf(f: List<Finding>) = when {
        f.any { it.severity == Severity.DANGER } -> RiskLevel.HIGH_RISK
        f.any { it.severity == Severity.WARNING } -> RiskLevel.CAUTION
        else -> RiskLevel.NO_HEURISTIC_FLAGS
    }

    /** Returns (asciiHost, displayHost). */
    private fun inspectHost(host: String, add: (FindingKind, Severity, String) -> Unit): Pair<String, String> {
        if (host.startsWith("[")) {
            add(FindingKind.IP_ADDRESS_HOST, Severity.WARNING, "The link points to a raw IPv6 address instead of a website name.")
            return host to host
        }
        when (ipKind(host)) {
            IpKind.PLAIN -> {
                add(FindingKind.IP_ADDRESS_HOST, Severity.WARNING, "The link points to a raw IP address ($host) instead of a website name.")
                if (isPrivateV4(host)) add(FindingKind.LOCAL_ADDRESS, Severity.INFO, "This IP address is on a private or local network.")
                return host to host
            }
            IpKind.OBFUSCATED -> {
                add(FindingKind.OBFUSCATED_IP_HOST, Severity.DANGER, "The host '$host' is an IP address written in a disguised numeric form.")
                return host to host
            }
            IpKind.NONE -> Unit
        }
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".localhost")) {
            add(FindingKind.LOCAL_ADDRESS, Severity.INFO, "This address refers to the local device or network.")
        }
        if (SHORTENERS.any { host == it || host.endsWith(".$it") }) {
            add(FindingKind.URL_SHORTENER, Severity.WARNING, "'$host' is a link shortener or redirect service: the final destination is hidden until you open it.")
        }
        val labels = host.split('.')
        if (labels.size > 5) add(FindingKind.EXCESSIVE_SUBDOMAINS, Severity.INFO, "The host name has many subdomains (${labels.size} parts); the registrable domain is only the last two or three.")

        var ascii = host
        var display = host
        val hasPuny = labels.any { it.startsWith("xn--") }
        val nonAscii = host.any { it.code > 127 }
        if (hasPuny) {
            display = try { IDN.toUnicode(host, IDN.ALLOW_UNASSIGNED) } catch (e: Exception) { host }
            add(FindingKind.PUNYCODE_HOST, Severity.WARNING,
                "The host uses punycode: it is shown as '$display' but is really '$host'. Check it for look-alike characters.")
        } else if (nonAscii) {
            ascii = try { IDN.toASCII(host, IDN.ALLOW_UNASSIGNED) } catch (e: Exception) { host }
            add(FindingKind.NON_ASCII_HOST, Severity.WARNING, "The host contains non-ASCII characters; the network address is '$ascii'.")
        }
        if (mixedScript(display)) {
            add(FindingKind.MIXED_SCRIPT_HOST, Severity.DANGER,
                "A part of the host name mixes alphabets (for example Latin and Cyrillic), a common trick to imitate another website.")
        }
        return ascii to display
    }

    private enum class IpKind { NONE, PLAIN, OBFUSCATED }

    private fun ipKind(host: String): IpKind {
        val parts = host.split('.')
        if (parts.size !in 1..4) return IpKind.NONE
        val numeric = Regex("^(0x[0-9a-f]+|[0-9]+)$")
        if (!parts.all { numeric.matches(it) }) return IpKind.NONE
        val plain = parts.size == 4 && parts.all { p -> p.all(Char::isDigit) && (p == "0" || !p.startsWith("0")) && p.length <= 3 && p.toInt() <= 255 }
        return if (plain) IpKind.PLAIN else IpKind.OBFUSCATED
    }

    private fun isPrivateV4(host: String): Boolean {
        val p = host.split('.').map { it.toInt() }
        return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31) || (p[0] == 169 && p[1] == 254)
    }

    private fun mixedScript(host: String): Boolean = host.split('.').any { label ->
        val scripts = HashSet<Character.UnicodeScript>()
        label.codePoints().forEach { cp ->
            if (Character.isLetter(cp)) {
                val sc = Character.UnicodeScript.of(cp)
                if (sc != Character.UnicodeScript.COMMON && sc != Character.UnicodeScript.INHERITED) scripts.add(sc)
            }
        }
        scripts.size > 1
    }
}
