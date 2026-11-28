package com.patronhubdevs.qrstudio.domain.shield

enum class Verdict(val label: String) {
    DANGEROUS("Dangerous"),
    /** A domain blocklist lists the address in a content category the user blocks (pornography, gambling, optionally advertising/tracking). Not a security finding. */
    CATEGORY_BLOCKED("Blocked category"),
    SUSPICIOUS("Suspicious"),
    NO_KNOWN_THREAT("No known threat"),
    UNKNOWN("Unknown"),
}

enum class Strength { WEAK, MODERATE, STRONG }

/** One observation about a URL. Indicators are evidence, not verdicts. */
data class Indicator(val id: String, val strength: Strength, val points: Int, val title: String, val explanation: String)

enum class EngineKind {
    /** Rules over the address text, run on the device. Can make a link SUSPICIOUS, never DANGEROUS. */
    LOCAL_HEURISTIC,
    /** A threat-intelligence source (live API or cached feed). Only these can CONFIRM a threat. */
    THREAT_INTELLIGENCE,
    /** Advisory scorer. Never confirmed intelligence; can only support other evidence. */
    ADVISORY_CLASSIFIER,
}

enum class Outcome {
    THREAT_CONFIRMED, INDICATORS_FOUND, NOTHING_FOUND, UNAVAILABLE,
    /** Listed in a content category that is blocked (pornography, gambling, or advertising/tracking when the user chose to block them). Not a threat finding. */
    CATEGORY_BLOCKED,
    /** Listed in an informational category (advertising, tracking, general blocklist) that is not blocked. The source did not report a threat. */
    INFORMATIONAL_MATCH,
}

enum class UnavailableReason(val text: String) {
    DISABLED("turned off"),
    NOT_CONFIGURED("not configured"),
    NO_DATA("no data available on this device"),
    STALE("its data is too old to rely on"),
    TIMEOUT("it did not answer in time"),
    NETWORK_ERROR("a network or TLS problem"),
    RATE_LIMITED("a rate limit or quota was reached"),
    AUTH_ERROR("the service rejected the request (check the key or proxy settings)"),
    UNEXPECTED_RESPONSE("it sent an answer the app does not understand"),
    ERROR("an unexpected error"),
}

data class EngineResult(
    val engineId: String,
    val engineName: String,
    val kind: EngineKind,
    val outcome: Outcome,
    val indicators: List<Indicator> = emptyList(),
    val detail: String = "",
    /** Where the data came from, e.g. "PhishTank feed updated 2026-11-17 10:00 UTC". */
    val source: String? = null,
    val checkedAtMs: Long? = null,
    /** After this time a cached copy of this result must not be reused. */
    val expiresAtMs: Long? = null,
    val fromCache: Boolean = false,
    val unavailable: UnavailableReason? = null,
    /** 0..100, advisory scorer only. */
    val score: Int? = null,
    val threatTypes: List<String> = emptyList(),
    /** The categories and sources behind a domain-blocklist result. Empty for engines that do not classify. */
    val categoryMatches: List<CategoryMatch> = emptyList(),
) {
    companion object {
        fun unavailable(engine: ThreatEngine, reason: UnavailableReason, detail: String = "", now: Long? = null) = EngineResult(
            engine.id, engine.name, engine.kind, Outcome.UNAVAILABLE, detail = detail.ifEmpty { "Not consulted: ${reason.text}." }, checkedAtMs = now, unavailable = reason,
        )
    }
}

/** A detection provider. Implementations are independent and replaceable. */
interface ThreatEngine {
    val id: String
    val name: String
    val kind: EngineKind
    /** Engines that need the network only run when the user has allowed online checks. */
    val requiresNetwork: Boolean
    suspend fun analyze(url: NormalizedUrl): EngineResult
}

enum class OpenPolicy {
    /** May be opened after the user's permission and warning (see the open-link flow). */
    ALLOWED_WITH_CONFIRMATION,
    /** Confirmed dangerous: blocked unless the user switched on the explicit override setting. */
    BLOCKED_BY_DEFAULT,
    /** Not a web address, a dangerous scheme or malformed: never opened from a scan. */
    NEVER,
}

data class ThreatAssessment(
    val verdict: Verdict,
    /** 0..100. For UNKNOWN it reflects local checks only and is shown as such. */
    val riskScore: Int,
    val headline: String,
    val explanations: List<String>,
    val indicators: List<Indicator>,
    val openPolicy: OpenPolicy,
    val caveat: String,
)

data class ScanOptions(
    val onlineAllowed: Boolean = false,
    val classifierEnabled: Boolean = true,
)

data class SecurityScanResult(
    val url: NormalizedUrl,
    val engineResults: List<EngineResult>,
    val assessment: ThreatAssessment,
    val scannedAtMs: Long,
    val onlineAttempted: Boolean,
)
