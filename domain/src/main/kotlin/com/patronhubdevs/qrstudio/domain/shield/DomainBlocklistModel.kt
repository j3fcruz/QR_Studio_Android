package com.patronhubdevs.qrstudio.domain.shield

import java.net.IDN
import java.security.MessageDigest
import java.util.Locale

/** How a category is treated by the verdict logic. */
enum class CategorySeverity {
    /** Reported security threat: the scan result is DANGEROUS (blocked by default). */
    DANGEROUS,
    /** A content category the user blocks (pornography, gambling): the result is CATEGORY_BLOCKED. Never presented as phishing or malware. */
    BLOCKED_CATEGORY,
    /** Advertising, tracking and general-purpose lists: informational, and only blocked when the user turns that on. */
    INFORMATIONAL,
}

/**
 * Categories a domain blocklist record can carry. [bit] is the position in the 16-bit category mask of the DBL1 file format
 * (see docs/domain-blocklist-format.md) and MUST match CATEGORY_BITS in scripts/build_domain_blocklist.py. Bit 6 is reserved.
 */
enum class ThreatCategory(val bit: Int, val label: String, val severity: CategorySeverity) {
    PHISHING(0, "Phishing", CategorySeverity.DANGEROUS),
    SCAM(1, "Scam", CategorySeverity.DANGEROUS),
    MALWARE(2, "Malware", CategorySeverity.DANGEROUS),
    /** HaGeZi "threat intelligence" style lists mix malware, phishing and scam hosts and do not say which one a host is. */
    THREAT_INTEL(3, "Threat intelligence (threat type not specified)", CategorySeverity.DANGEROUS),
    PORNOGRAPHY(4, "Pornography", CategorySeverity.BLOCKED_CATEGORY),
    GAMBLING(5, "Gambling", CategorySeverity.BLOCKED_CATEGORY),
    /** StevenBlack's combined extension: the host is gambling, pornography or fake news, and the file does not say which. */
    CONTENT_COMBINED(7, "Gambling, pornography or fake news (combined list)", CategorySeverity.BLOCKED_CATEGORY),
    ADVERTISING(8, "Advertising", CategorySeverity.INFORMATIONAL),
    TRACKING(9, "Tracking", CategorySeverity.INFORMATIONAL),
    GENERAL(10, "General blocklist (category not specified)", CategorySeverity.INFORMATIONAL);

    companion object {
        /** Union of every defined bit. A record with any other bit set, or with no bit set, is invalid in format 1. */
        val KNOWN_MASK: Int = values().fold(0) { m, c -> m or (1 shl c.bit) }
        fun fromMask(mask: Int): Set<ThreatCategory> = values().filterTo(LinkedHashSet()) { mask and (1 shl it.bit) != 0 }
    }
}

/** One category a result is based on, with where it was listed. */
data class CategoryMatch(val category: ThreatCategory, val listedDomain: String, val sources: List<String>)

/**
 * A blocklist record that matched the scanned host or one of its parent domains. [categories] and [sources] are per record: they are the union
 * across the lists that contain the domain and do not say which list supplied which category.
 */
data class DomainMatch(val listedDomain: String, val categories: Set<ThreatCategory>, val sources: List<String>)

data class DomainBlocklistMeta(
    val entries: Int,
    val dataset: String,
    val version: String,
    /** When the file was built (from the file), not when it was imported. Staleness is judged by this. */
    val builtAtMs: Long,
    val importedAtMs: Long,
    val sizeBytes: Long,
    val sources: List<String>,
    /** SHA-256 over everything before the trailer, as stored in the file. Identifies the content. */
    val contentSha256: String,
)

/** Hostname handling shared by the builder's rules (scripts/build_domain_blocklist.py) and the lookup path: both must normalise identically. */
object HostNormalizer {
    const val MAX_CANDIDATES = 20
    private val LABEL = Regex("^[a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?$")
    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    private val URL_HOST = Regex("^[a-z][a-z0-9+.-]*://(?:[^/@]*@)?([^/:?#]+)")

    /**
     * Lowercase ASCII (IDNA/punycode) hostname, or null when [raw] is not a usable DNS name: empty, an IP literal, one label,
     * over-long or with invalid labels. Accepts a bare host or a URL (credentials, port, path, query and fragment are ignored).
     */
    fun normalize(raw: String): String? {
        var h = raw.trim().lowercase(Locale.ROOT)
        URL_HOST.find(h)?.let { h = it.groupValues[1] }
        h = h.trimEnd('.')
        if (h.isEmpty() || h.startsWith("[")) return null
        if (h.any { it.code > 127 }) h = try { IDN.toASCII(h).lowercase(Locale.ROOT) } catch (e: IllegalArgumentException) { return null }
        h = h.trimEnd('.')
        if (h.length > 253 || '.' !in h || IPV4.matches(h)) return null
        val labels = h.split('.')
        if (!labels.all { LABEL.matches(it) } || labels.last().all { it.isDigit() }) return null
        return h
    }

    /** [host] followed by its parent domains, most specific first, never down to a bare TLD: a.b.example.com, b.example.com, example.com. */
    fun candidates(host: String): List<String> {
        val labels = host.split('.')
        val out = ArrayList<String>(minOf(labels.size - 1, MAX_CANDIDATES))
        var i = maxOf(0, labels.size - MAX_CANDIDATES - 1) // a pathological 100-label host only needs its right-most labels checked
        while (labels.size - i >= 2) { out += labels.subList(i, labels.size).joinToString("."); i++ }
        return out // most specific first: i grows from left to right, so the order already runs specific -> general
    }
}

/** First 8 bytes of SHA-256 over the ASCII hostname, as a big-endian 64-bit value compared as UNSIGNED. */
object DomainHash {
    fun of(host: String): Long {
        val d = MessageDigest.getInstance("SHA-256").digest(host.toByteArray(Charsets.US_ASCII))
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (d[i].toLong() and 0xFF)
        return v
    }
}
