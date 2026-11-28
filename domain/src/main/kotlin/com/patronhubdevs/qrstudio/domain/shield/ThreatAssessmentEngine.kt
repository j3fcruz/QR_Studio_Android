package com.patronhubdevs.qrstudio.domain.shield

/**
 * Deterministic verdict aggregation. Same inputs always give the same verdict and explanation.
 *
 *  - A confirmed match from a threat-intelligence engine => DANGEROUS (nothing can override it).
 *  - Strong local indicators (or enough weaker ones, or a moderate one backed by a high advisory score) => SUSPICIOUS.
 *  - Conflicting results => the more cautious verdict.
 *  - NO_KNOWN_THREAT only when at least one intelligence source actually answered "not listed" and nothing looks suspicious.
 *  - If no intelligence source could be consulted and nothing looks suspicious => UNKNOWN. Never "safe".
 *  - The advisory scorer is never intelligence: it cannot create DANGEROUS and cannot lower anything.
 */
class ThreatAssessmentEngine(private val suspiciousPoints: Int = 35, private val advisoryThreshold: Int = 70) {

    private fun threatText(r: EngineResult): String =
        r.categoryMatches.map { it.category.label.lowercase() }.distinct().joinToString().ifEmpty { r.threatTypes.joinToString().lowercase().replace('_', ' ').ifEmpty { "known threat" } }

    private fun categoryText(r: EngineResult): String {
        val cats = r.categoryMatches.map { it.category.label.lowercase() }.distinct().joinToString()
        val sources = r.categoryMatches.flatMap { it.sources }.distinct().joinToString()
        return cats.ifEmpty { "category not specified" } + if (sources.isNotEmpty()) "; listed by $sources" else ""
    }

    fun assess(url: NormalizedUrl, results: List<EngineResult>): ThreatAssessment {
        val intel = results.filter { it.kind == EngineKind.THREAT_INTELLIGENCE }
        val confirmed = intel.filter { it.outcome == Outcome.THREAT_CONFIRMED }
        val categoryBlocked = intel.filter { it.outcome == Outcome.CATEGORY_BLOCKED }
        val informational = intel.filter { it.outcome == Outcome.INFORMATIONAL_MATCH }
        // An informational match is still an answer: the source was consulted and reported no threat.
        val intelClean = intel.filter { it.outcome == Outcome.NOTHING_FOUND || it.outcome == Outcome.INFORMATIONAL_MATCH }
        val heuristic = results.filter { it.kind == EngineKind.LOCAL_HEURISTIC && it.outcome != Outcome.UNAVAILABLE }
        val indicators = heuristic.flatMap { it.indicators }.distinctBy { it.id }.sortedWith(compareByDescending<Indicator> { it.strength.ordinal }.thenByDescending { it.points })
        val points = indicators.sumOf { it.points }.coerceAtMost(100)
        val strong = indicators.any { it.strength == Strength.STRONG }
        val moderate = indicators.any { it.strength == Strength.MODERATE }
        val advisory = results.firstOrNull { it.kind == EngineKind.ADVISORY_CLASSIFIER && it.outcome != Outcome.UNAVAILABLE }?.score
        val advisoryHigh = advisory != null && advisory >= advisoryThreshold
        val suspicious = strong || points >= suspiciousPoints || (moderate && advisoryHigh)

        val verdict = when {
            confirmed.isNotEmpty() -> Verdict.DANGEROUS
            categoryBlocked.isNotEmpty() -> Verdict.CATEGORY_BLOCKED
            suspicious -> Verdict.SUSPICIOUS
            intelClean.isNotEmpty() -> Verdict.NO_KNOWN_THREAT
            else -> Verdict.UNKNOWN
        }

        val lines = ArrayList<String>()
        for (c in confirmed) lines += "${c.engineName} lists this address as a threat (${threatText(c)})" + (c.source?.let { ". Source: $it" } ?: "") + "."
        for (c in categoryBlocked) lines += "${c.engineName}: this address is in a blocked category (${categoryText(c)}). This is a content category, not a reported security threat."
        for (c in informational) lines += "${c.engineName}: listed as ${categoryText(c)}. Informational only; no threat was reported."
        if (confirmed.isNotEmpty() && (intelClean.isNotEmpty() || indicators.isEmpty()))
            lines += "Other checks found nothing, but a confirmed threat-intelligence match decides the result."
        if (verdict == Verdict.SUSPICIOUS && intelClean.isNotEmpty())
            lines += "Conflicting results: ${intelClean.joinToString { it.engineName }} did not list this address, but the address itself shows warning signs. The cautious result is used."
        indicators.filter { it.strength != Strength.WEAK || verdict != Verdict.NO_KNOWN_THREAT }.take(6).forEach { lines += "${it.title}: ${it.explanation}" }
        if (verdict == Verdict.NO_KNOWN_THREAT) {
            lines += "${intelClean.joinToString { it.engineName }} did not list this address as a threat."
            if (indicators.isEmpty()) lines += "The local checks found no warning signs in the address."
        }
        if (advisory != null) lines += "Advisory score: $advisory/100 from a hand-weighted local scorer. It is not confirmed intelligence and cannot decide a verdict on its own."
        for (r in results.filter { it.outcome == Outcome.UNAVAILABLE && it.kind == EngineKind.THREAT_INTELLIGENCE }) lines += "${r.engineName}: not consulted (${r.unavailable?.text ?: "unavailable"})."
        if (verdict == Verdict.UNKNOWN) lines += "No threat-intelligence source could be consulted, so this address could not be checked against known threats."

        val headline = when (verdict) {
            Verdict.DANGEROUS -> "Confirmed threat: do not open this link."
            Verdict.CATEGORY_BLOCKED -> "Blocked category: ${categoryBlocked.flatMap { r -> r.categoryMatches.map { it.category.label } }.distinct().joinToString().ifEmpty { "blocked content" }}."
            Verdict.SUSPICIOUS -> if (strong) "Strong warning signs: this link is suspicious." else "Several warning signs: this link is suspicious."
            Verdict.NO_KNOWN_THREAT -> "No known threat found."
            Verdict.UNKNOWN -> "Could not be verified."
        }
        val caveat = when (verdict) {
            Verdict.NO_KNOWN_THREAT -> "\"No known threat\" only means no consulted source lists this address. It does not guarantee that the website is legitimate."
            Verdict.UNKNOWN -> "\"Unknown\" does not mean safe. Treat the link with the same care as any unverified link."
            Verdict.SUSPICIOUS -> "Warning signs are heuristics, not proof: the site may still be harmless."
            Verdict.DANGEROUS -> "Threat lists can contain mistakes or outdated entries, but the app blocks this link by default."
            Verdict.CATEGORY_BLOCKED -> "The address is in a content category your blocklist covers. It is not reported as phishing, malware or a scam, and category lists can contain mistakes."
        }

        val risk = when (verdict) {
            Verdict.DANGEROUS -> 100
            Verdict.SUSPICIOUS -> (points + (if (moderate && advisoryHigh) minOf(10, (advisory!! - 50) / 5) else 0)).coerceIn(40, 89)
            else -> points.coerceAtMost(34)
        }
        val policy = when {
            !url.isWeb || !url.valid || indicators.any { it.id == "DANGEROUS_SCHEME" } -> OpenPolicy.NEVER
            verdict == Verdict.DANGEROUS || verdict == Verdict.CATEGORY_BLOCKED -> OpenPolicy.BLOCKED_BY_DEFAULT
            else -> OpenPolicy.ALLOWED_WITH_CONFIRMATION
        }
        return ThreatAssessment(verdict, risk, headline, lines, indicators, policy, caveat)
    }
}
