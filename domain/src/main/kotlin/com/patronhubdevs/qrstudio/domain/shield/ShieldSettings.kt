package com.patronhubdevs.qrstudio.domain.shield

import kotlinx.coroutines.flow.Flow

enum class WebRiskMode { OFF, PROXY, DIRECT }

/**
 * QR Shield configuration. Credentials are held in memory only as long as needed and are stored encrypted (see the data module);
 * [toString] never prints them.
 */
data class ShieldSettings(
    /** Master switch for ANY check that sends a URL to a third party. Off by default. */
    val onlineChecksEnabled: Boolean = false,
    /** The user has read and accepted the disclosure of what is sent where. Online checks need BOTH flags. */
    val disclosureAcknowledged: Boolean = false,
    /** Run the online check automatically after each scan (only meaningful when online checks are allowed). Off by default. */
    val autoCheckAfterScan: Boolean = false,
    val webRiskMode: WebRiskMode = WebRiskMode.OFF,
    val proxyUrl: String = "",
    val proxyToken: String = "",
    val webRiskApiKey: String = "",
    /** Download PhishTank's public list (no scanned URL is sent). Separate consent from online URL checks. */
    val phishTankFeedEnabled: Boolean = false,
    val phishTankAppKey: String = "",
    val classifierEnabled: Boolean = true,
    /** Lets the user open links QR Shield confirmed as dangerous. Off by default: dangerous links stay blocked. */
    val allowOverrideDangerous: Boolean = false,
    /** Domain blocklist categories to block. Security categories are always dangerous and have no switch. */
    val blockPornography: Boolean = true,
    val blockGambling: Boolean = true,
    val blockAdvertising: Boolean = false,
    val blockTracking: Boolean = false,
) {
    val onlineAllowed: Boolean get() = onlineChecksEnabled && disclosureAcknowledged
    val domainBlockPolicy: DomainBlockPolicy get() = DomainBlockPolicy(blockPornography, blockGambling, blockAdvertising, blockTracking)

    override fun toString() = "ShieldSettings(online=$onlineChecksEnabled, consent=$disclosureAcknowledged, auto=$autoCheckAfterScan, mode=$webRiskMode, " +
        "proxy=${if (proxyUrl.isEmpty()) "unset" else "set"}, token=${mask(proxyToken)}, key=${mask(webRiskApiKey)}, feed=$phishTankFeedEnabled, feedKey=${mask(phishTankAppKey)}, " +
        "classifier=$classifierEnabled, override=$allowOverrideDangerous, block=[porn=$blockPornography, gambling=$blockGambling, ads=$blockAdvertising, tracking=$blockTracking])"

    private fun mask(s: String) = if (s.isEmpty()) "unset" else "***"
}

interface ShieldSettingsRepository {
    val settings: Flow<ShieldSettings>
    suspend fun update(transform: (ShieldSettings) -> ShieldSettings)
}

object ShieldDisclosure {
    const val ONLINE_TEXT = "With online checks on, the address you scan is sent to Google Web Risk (directly with your own API key, or through a proxy you operate). " +
        "Credentials and the part after # are removed first, and the query is removed when it looks like it contains a secret. " +
        "Google or your proxy operator may log the request. Nothing is sent while online checks are off, and QR images are never uploaded."
    const val FEED_TEXT = "Updating the PhishTank list downloads a public list of verified phishing addresses from data.phishtank.com. " +
        "No scanned address is sent. PhishTank (operated by Cisco Talos) sees your network address and, if you enter one, your application key."
    const val ATTRIBUTION = "Verified phishing data: PhishTank (phishtank.com), operated by Cisco Talos Intelligence Group."
    const val DOMAIN_LIST_TEXT = "The domain blocklist is a file you import. It is built from public community blocklists (see the sources shown after import), works entirely on the device, " +
        "and sends nothing anywhere. A listing there is not a PhishTank verification: pornography and gambling matches are content categories, not threats."
}

/** Validates user-entered endpoints so a misconfigured proxy cannot point the app at its own device or internal network. */
object EndpointValidator {
    /** Returns null when [url] is acceptable as a proxy base URL, otherwise a message for the user. */
    fun validateProxyUrl(url: String): String? {
        val u = url.trim()
        if (u.isEmpty()) return "Enter the proxy address."
        if (u.length > 200) return "The address is too long."
        if (u.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return "The address contains spaces or control characters."
        val p = com.patronhubdevs.qrstudio.domain.security.UrlParser.parse(u) ?: return "Enter a full address starting with https://."
        if (p.scheme != "https") return "Only https:// addresses are allowed."
        if (!p.hasAuthority || p.host.isEmpty()) return "The address has no host name."
        if (p.userInfo != null) return "Remove the user name or password from the address."
        if (p.portText != null && (p.port == null || p.port !in 1..65535)) return "The port is not valid."
        if (p.rest.contains('?') || p.rest.contains('#')) return "Remove everything after ? or # from the address."
        val h = p.host
        if (h.startsWith("[")) return "IPv6 address literals are not allowed; use a host name."
        if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".internal") || h.endsWith(".lan") || h.endsWith(".home.arpa")) return "Local and internal addresses are not allowed."
        UrlNormalizer.parseIpv4(h)?.let { ip -> return if (isPrivateOrReserved(ip)) "Private and local network addresses are not allowed." else "Use a host name, not an IP address." }
        if (!Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$").matches(h)) return "The host name is not valid."
        return null
    }

    fun isPrivateOrReserved(ip: IntArray): Boolean {
        val (a, b) = ip[0] to ip[1]
        return a == 0 || a == 10 || a == 127 || a >= 224 || (a == 100 && b in 64..127) || (a == 169 && b == 254) || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 192 && b == 0) || (a == 198 && (b == 18 || b == 19))
    }
}
