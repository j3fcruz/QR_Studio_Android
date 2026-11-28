package com.patronhubdevs.qrstudio.domain.shield

import com.patronhubdevs.qrstudio.domain.security.FindingKind
import com.patronhubdevs.qrstudio.domain.security.UrlInspector

/**
 * Local, offline rules over the address text. It reuses [UrlInspector] for the structural findings and adds brand, redirect and obfuscation checks.
 * HTTPS never lowers the score and plain HTTP is only a weak signal. This engine can make a link SUSPICIOUS; only threat intelligence can make it DANGEROUS.
 */
class UrlHeuristicAnalyzer : ThreatEngine {
    override val id = ID
    override val name = "Local URL heuristics"
    override val kind = EngineKind.LOCAL_HEURISTIC
    override val requiresNetwork = false

    override suspend fun analyze(url: NormalizedUrl): EngineResult = analyzeNow(url)

    fun analyzeNow(n: NormalizedUrl): EngineResult {
        val found = LinkedHashMap<String, Indicator>()
        fun add(id: String, s: Strength, pts: Int, title: String, why: String) { found.putIfAbsent(id, Indicator(id, s, pts, title, why)) }

        if (!n.valid && n.scheme.isEmpty()) add("MALFORMED", Strength.STRONG, 45, "Not a valid web address", "The text could not be read as an address, so it cannot be checked or opened.")
        else if (!n.valid) add("MALFORMED", Strength.STRONG, 45, "Malformed address", "The host name or port is invalid, which is typical of obfuscated or broken links.")
        if (UrlNormalizer.ISSUE_CONTROL_CHARS in n.issues) add("CONTROL_CHARS", Strength.MODERATE, 20, "Hidden control characters", "The address contains invisible characters, sometimes used to disguise a link.")

        // structural findings from the existing inspector
        for (f in UrlInspector.inspect(n.original).findings) when (f.kind) {
            FindingKind.DANGEROUS_SCHEME -> add("DANGEROUS_SCHEME", Strength.STRONG, 60, "Dangerous link type", f.message)
            FindingKind.NON_WEB_SCHEME -> add("NON_WEB_SCHEME", Strength.MODERATE, 25, "Not a web link", f.message)
            FindingKind.EMBEDDED_CREDENTIALS -> if (f.severity.ordinal >= 2) add("USERINFO_DECEPTIVE", Strength.STRONG, 45, "Misleading name before the @ sign", f.message)
                else add("USERINFO_PRESENT", Strength.MODERATE, 25, "Login details inside the link", f.message)
            FindingKind.IP_ADDRESS_HOST -> add("IP_HOST", Strength.MODERATE, 25, "Raw IP address instead of a name", f.message)
            FindingKind.OBFUSCATED_IP_HOST -> add("OBFUSCATED_IP", Strength.STRONG, 45, "Disguised IP address", f.message)
            FindingKind.URL_SHORTENER -> add("SHORTENER", Strength.MODERATE, 20, "Link shortener", f.message)
            FindingKind.PUNYCODE_HOST -> add("PUNYCODE", Strength.MODERATE, 20, "Punycode (internationalised) host", f.message)
            FindingKind.NON_ASCII_HOST -> add("NON_ASCII_HOST", Strength.MODERATE, 20, "Non-ASCII characters in the host", f.message)
            FindingKind.MIXED_SCRIPT_HOST -> add("MIXED_SCRIPT", Strength.STRONG, 45, "Mixed alphabets in one name", f.message)
            FindingKind.PERCENT_ENCODED_HOST -> add("PERCENT_HOST", Strength.STRONG, 45, "Encoded host name", f.message)
            FindingKind.NONSTANDARD_PORT -> add("ODD_PORT", Strength.WEAK, 10, "Unusual port", f.message)
            FindingKind.EXCESSIVE_SUBDOMAINS -> add("MANY_SUBDOMAINS", Strength.WEAK, 10, "Many subdomains", f.message)
            FindingKind.LONG_URL -> add("LONG_URL", Strength.WEAK, 5, "Very long address", f.message)
            FindingKind.BACKSLASH -> add("BACKSLASH", Strength.MODERATE, 20, "Backslash in the address", f.message)
            FindingKind.MALFORMED_URL -> if (n.isWeb) add("MALFORMED", Strength.MODERATE, 25, "Odd address structure", f.message)
            else -> Unit
        }

        if (n.isWeb && n.valid) {
            val host = n.host
            val isIp = host.startsWith("[") || UrlNormalizer.parseIpv4(host) != null
            if (n.scheme == "http") add("NO_HTTPS", Strength.WEAK, 8, "Not encrypted (http)", "The page is loaded without encryption. That alone does not make a link a phishing link.")

            if (!isIp) {
                val registrable = Brands.registrableDomain(host)
                val regLabel = Brands.registrableLabel(host)
                val subLabels = host.removeSuffix(".$registrable").split('.').filter { it.isNotEmpty() && host != registrable }
                val subTokens = subLabels.flatMap { it.split('-') }
                val regTokens = regLabel.split('-')
                for (b in Brands.ALL) {
                    if (registrable in b.officialDomains) continue
                    if (b.token in subTokens) { add("BRAND_IN_SUBDOMAIN", Strength.STRONG, 45, "Brand name used as a subdomain", "\"${b.token}\" appears in the host, but the address really belongs to $registrable, not to ${b.token}."); break }
                    if (b.token in regTokens || (regLabel.contains(b.token) && regLabel != b.token)) { add("BRAND_LOOKALIKE", Strength.MODERATE, 30, "Brand name inside another domain", "\"${b.token}\" is part of the domain name $registrable, which is not an official ${b.token} domain."); break }
                    val plain = Brands.unLeet(regLabel)
                    if (plain != regLabel && (plain == b.token || plain.contains(b.token))) { add("BRAND_TYPO", Strength.MODERATE, 35, "Digits imitating letters", "\"$regLabel\" looks like \"${b.token}\" with digits or symbols swapped for letters."); break }
                    if (b.token.length >= 5 && Brands.editDistance(regLabel, b.token) == 1) { add("BRAND_TYPO", Strength.MODERATE, 30, "Name one letter away from a brand", "\"$regLabel\" is one character away from \"${b.token}\"."); break }
                }
                if (n.displayHost.any { it.code > 127 }) {
                    val sk = Brands.skeleton(n.displayHost.lowercase()); val skReg = Brands.registrableLabel(sk)
                    // The displayed host contains non-ASCII characters, so it cannot be an official (ASCII) domain; if replacing look-alikes yields a brand, it is imitating it.
                    Brands.ALL.firstOrNull { b -> sk != n.displayHost.lowercase() && (skReg == b.token || skReg.contains(b.token)) }?.let { b ->
                        add("HOMOGRAPH_BRAND", Strength.STRONG, 50, "Look-alike characters imitating a brand", "The host uses characters that look like Latin letters and reads as \"${b.token}\" when they are replaced.")
                    }
                }
                if (host.count { it == '-' } >= 3) add("MANY_HYPHENS", Strength.WEAK, 8, "Many hyphens in the host", "Names stuffed with hyphens are common in throwaway phishing domains.")
                if (host.substringAfterLast('.') in ABUSED_TLDS) add("ABUSED_TLD", Strength.WEAK, 8, "Domain ending often abused", "\".${host.substringAfterLast('.')}\" is frequently used by throwaway sites. Many legitimate sites use it too.")
            }

            val lowerPath = (n.path + "?" + (n.query ?: "")).lowercase()
            val keywords = KEYWORDS.filter { host.contains(it) || lowerPath.contains(it) }
            if (keywords.size >= 3) add("KEYWORDS", Strength.MODERATE, 15, "Several credential-related words", "Words such as ${keywords.take(3).joinToString { "\"$it\"" }} appear in the address, a common phishing pattern.")
            else if (keywords.isNotEmpty()) add("KEYWORDS", Strength.WEAK, 8, "Credential-related word", "\"${keywords.first()}\" appears in the address. Many legitimate pages use it.")

            n.query?.split('&')?.forEach { pair ->
                val eq = pair.indexOf('='); if (eq <= 0) return@forEach
                val name = pair.substring(0, eq).lowercase(); val value = decodeOnce(pair.substring(eq + 1)).lowercase()
                if (name in REDIRECT_PARAMS && (value.startsWith("http://") || value.startsWith("https://") || value.startsWith("//")))
                    add("REDIRECT_PARAM", Strength.MODERATE, 20, "Redirect to another address", "The \"$name\" parameter points to another address${targetHost(value)?.let { " ($it)" } ?: ""}, which can bounce a visitor to a different site.")
            }
            if (Regex("(?i)/(https?:|%68%74%74%70)").containsMatchIn(n.path.drop(1)) || n.path.contains("//")) add("PATH_EMBEDDED_URL", Strength.WEAK, 8, "Another address inside the path", "The path contains what looks like a second address, a common redirect trick.")
            val rawTail = n.original.substringAfter("://", n.original)
            if (Regex("(?i)%25[0-9a-f]{2}").containsMatchIn(rawTail)) add("DOUBLE_ENCODING", Strength.MODERATE, 20, "Doubly encoded characters", "The address is percent-encoded twice, which is used to slip past filters.")
            val encodedChars = Regex("(?i)%[0-9a-f]{2}").findAll(rawTail).count()
            if (rawTail.length > 20 && encodedChars * 3 > rawTail.length * 0.3) add("HEAVY_ENCODING", Strength.WEAK, 10, "Mostly encoded characters", "Much of the address is percent-encoded, which can hide its real content.")
        }

        val indicators = found.values.sortedWith(compareByDescending<Indicator> { it.strength.ordinal }.thenByDescending { it.points })
        return EngineResult(
            id, name, kind, if (indicators.isEmpty()) Outcome.NOTHING_FOUND else Outcome.INDICATORS_FOUND, indicators,
            detail = if (indicators.isEmpty()) "No warning signs found in the address text. This is not proof that the site is legitimate." else "${indicators.size} warning sign(s) in the address text.",
        )
    }

    private fun decodeOnce(s: String) = try { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (e: IllegalArgumentException) { s }
    private fun targetHost(v: String): String? = UrlNormalizer.normalize(v.removePrefix("//").let { if (v.startsWith("//")) "https://$it" else v }).takeIf { it.isWeb }?.displayHost?.takeIf { it.isNotEmpty() }

    companion object {
        const val ID = "local-heuristics"
        private val REDIRECT_PARAMS = setOf("url", "redirect", "redirect_uri", "redirect_url", "redir", "next", "continue", "return", "returnurl", "return_to", "goto", "dest", "destination", "target", "link", "u")
        private val KEYWORDS = listOf("login", "signin", "verify", "secure", "account", "update", "password", "wallet", "confirm", "banking", "suspend", "unlock")
        private val ABUSED_TLDS = setOf("zip", "mov", "top", "xyz", "click", "country", "gq", "tk", "ml", "cf", "ga", "icu", "buzz", "cyou", "monster", "rest", "support")
    }
}
