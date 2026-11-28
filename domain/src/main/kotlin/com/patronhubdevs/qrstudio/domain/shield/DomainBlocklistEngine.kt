package com.patronhubdevs.qrstudio.domain.shield

import java.io.IOException
import java.time.Instant

/**
 * Which listed categories the user wants blocked. Security categories (phishing, scam, malware, threat intelligence) are always DANGEROUS and cannot be
 * switched off here. Pornography and gambling are blocked by default (a user who installs a blocklist for them expects that); advertising and tracking
 * are informational unless the user opts in.
 */
data class DomainBlockPolicy(
    val blockPornography: Boolean = true,
    val blockGambling: Boolean = true,
    val blockAdvertising: Boolean = false,
    val blockTracking: Boolean = false,
) {
    fun severityOf(c: ThreatCategory): CategorySeverity = when {
        c.severity == CategorySeverity.DANGEROUS -> CategorySeverity.DANGEROUS
        blocked(c) -> CategorySeverity.BLOCKED_CATEGORY
        else -> CategorySeverity.INFORMATIONAL
    }

    private fun blocked(c: ThreatCategory) = when (c) {
        ThreatCategory.PORNOGRAPHY -> blockPornography
        ThreatCategory.GAMBLING -> blockGambling
        // The combined list does not say whether a host is gambling, pornography or fake news; it is blocked when the user blocks either of the first two.
        ThreatCategory.CONTENT_COMBINED -> blockPornography || blockGambling
        ThreatCategory.ADVERTISING -> blockAdvertising
        ThreatCategory.TRACKING -> blockTracking
        else -> false
    }
}

/**
 * Offline threat intelligence from the installed domain blocklist. A match covers the host and every parent domain, never the URL path.
 *
 * Results are category-aware and never overstate what a list says:
 *  - THREAT_CONFIRMED only for phishing, scam, malware and threat-intelligence listings, worded as "listed by <sources>", NOT as PhishTank-style verified phishing;
 *  - CATEGORY_BLOCKED for pornography/gambling (and advertising/tracking when the user blocks them): a content category, never called a threat;
 *  - INFORMATIONAL_MATCH for everything else (shown, but it does not change the verdict).
 * A host that is not listed is only reported as "nothing found" while the list is fresh; an old list proves little (same rule as the PhishTank engine).
 */
class DomainBlocklistEngine(
    private val store: DomainBlocklistStore,
    private val policy: suspend () -> DomainBlockPolicy = { DomainBlockPolicy() },
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxAgeMs: Long = 30L * 24 * 3_600_000,
) : ThreatEngine {
    override val id = ID
    override val name = "Domain blocklist"
    override val kind = EngineKind.THREAT_INTELLIGENCE
    override val requiresNetwork = false

    override suspend fun analyze(url: NormalizedUrl): EngineResult {
        val now = clock()
        val meta = store.meta() ?: return EngineResult(id, name, kind, Outcome.UNAVAILABLE, detail = "No domain blocklist is installed on this device. Import one in QR Shield settings.", checkedAtMs = now, unavailable = UnavailableReason.NO_DATA)
        val label = "${meta.dataset} ${meta.version} (${meta.entries} domains; ${meta.sources.joinToString()}; built ${Instant.ofEpochMilli(meta.builtAtMs)})"
        if (!url.isWeb || !url.valid) return EngineResult(id, name, kind, Outcome.UNAVAILABLE, detail = "Not applicable: not a valid web address.", checkedAtMs = now, unavailable = UnavailableReason.NO_DATA)
        if (HostNormalizer.normalize(url.host) == null) return EngineResult(id, name, kind, Outcome.UNAVAILABLE, detail = "Not applicable: the address uses an IP address or a host name this list does not cover.", source = label, checkedAtMs = now, unavailable = UnavailableReason.NO_DATA)

        val match = try { store.lookup(url.host) } catch (e: IOException) {
            return EngineResult(id, name, kind, Outcome.UNAVAILABLE, detail = "The stored domain blocklist could not be read. Re-import it.", source = label, checkedAtMs = now, unavailable = UnavailableReason.ERROR)
        }
        if (match == null) {
            val ageMs = now - meta.builtAtMs
            if (ageMs > maxAgeMs) return EngineResult(id, name, kind, Outcome.UNAVAILABLE, detail = "The stored domain blocklist is ${ageMs / 86_400_000L} days old. A host missing from an old list proves little, so it was not used.", source = label, checkedAtMs = now, unavailable = UnavailableReason.STALE)
            return EngineResult(id, name, kind, Outcome.NOTHING_FOUND, detail = "Not on the installed domain blocklist. A blocklist only covers hosts its maintainers have listed.", source = label, checkedAtMs = now)
        }

        val p = policy()
        val byLevel = match.categories.groupBy { p.severityOf(it) }
        val listedBy = match.sources.joinToString().ifEmpty { "the blocklist" }
        val where = if (match.listedDomain == url.host) "'${match.listedDomain}'" else "'${match.listedDomain}' (a parent domain of ${url.host})"
        fun matches(cats: List<ThreatCategory>) = cats.map { CategoryMatch(it, match.listedDomain, match.sources) }
        fun names(cats: Collection<ThreatCategory>) = cats.joinToString { it.label.lowercase() }
        val danger = byLevel[CategorySeverity.DANGEROUS].orEmpty()
        val blocked = byLevel[CategorySeverity.BLOCKED_CATEGORY].orEmpty()
        val info = byLevel[CategorySeverity.INFORMATIONAL].orEmpty()
        return when {
            danger.isNotEmpty() -> EngineResult(
                id, name, kind, Outcome.THREAT_CONFIRMED, detail = "$where is listed as ${names(danger)} by $listedBy. This is a blocklist listing, not an individually verified phishing report." +
                    (if (blocked.isNotEmpty() || info.isNotEmpty()) " Also listed as ${names(blocked + info)}." else ""),
                source = label, checkedAtMs = now, threatTypes = danger.map { it.name }, categoryMatches = matches(danger))
            blocked.isNotEmpty() -> EngineResult(
                id, name, kind, Outcome.CATEGORY_BLOCKED, detail = "$where is listed as ${names(blocked)} by $listedBy. Blocked by your category settings; this is a content category, not a reported threat." +
                    (if (info.isNotEmpty()) " Also listed as ${names(info)}." else ""),
                source = label, checkedAtMs = now, categoryMatches = matches(blocked))
            else -> EngineResult(
                id, name, kind, Outcome.INFORMATIONAL_MATCH, detail = "$where is listed as ${names(info)} by $listedBy. Informational: no threat was reported and this category is not blocked.",
                source = label, checkedAtMs = now, categoryMatches = matches(info))
        }
    }

    companion object { const val ID = "domain-blocklist" }
}
