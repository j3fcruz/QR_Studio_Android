package com.patronhubdevs.qrstudio.domain.shield

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min

/**
 * An OPTIONAL, ADVISORY, offline scorer over URL-derived features.
 *
 * What it is: a fixed, hand-weighted logistic scoring function. The weights were chosen by the author from general knowledge of phishing patterns.
 * What it is NOT: a trained or evaluated machine-learning model. No dataset was used and NO accuracy, precision or recall is claimed or known.
 * It returns a 0..100 suspicion score and the features that contributed. It is never threat intelligence and the assessment engine only lets it
 * support other evidence; it cannot create or override a verdict.
 */
class FeatureUrlClassifier : ThreatEngine {
    override val id = ID
    override val name = "Local feature scorer (advisory)"
    override val kind = EngineKind.ADVISORY_CLASSIFIER
    override val requiresNetwork = false

    private data class Feature(val key: String, val title: String, val value: Double, val weight: Double)

    override suspend fun analyze(url: NormalizedUrl): EngineResult {
        if (!url.isWeb || !url.valid) return EngineResult(id, name, kind, Outcome.UNAVAILABLE, detail = "Not applicable: not a valid web address.", unavailable = UnavailableReason.NO_DATA)
        val features = features(url)
        val z = BIAS + features.sumOf { it.value * it.weight }
        val score = (100.0 / (1.0 + exp(-z))).toInt().coerceIn(0, 100)
        val top = features.filter { it.value * it.weight > 0.2 }.sortedByDescending { it.value * it.weight }.take(5)
        val indicators = top.map { Indicator("ADV_${it.key}", Strength.WEAK, 0, it.title, "Contributes to the advisory score (not evidence on its own).") }
        return EngineResult(id, name, kind, if (score >= 50) Outcome.INDICATORS_FOUND else Outcome.NOTHING_FOUND, indicators, detail = "Advisory suspicion score $score/100. $MODEL_DESCRIPTION", score = score)
    }

    private fun features(n: NormalizedUrl): List<Feature> {
        val host = n.host
        val isIp = host.startsWith("[") || UrlNormalizer.parseIpv4(host) != null
        val labels = host.split('.')
        val hostLetters = host.filter { it.isLetterOrDigit() }
        val digitRatio = if (hostLetters.isEmpty()) 0.0 else hostLetters.count { it.isDigit() }.toDouble() / hostLetters.length
        val registrable = Brands.registrableDomain(host)
        val subdomains = if (isIp) 0 else (labels.size - registrable.split('.').size).coerceAtLeast(0)
        val lower = (n.path + "?" + (n.query ?: "")).lowercase()
        val keywordCount = KEYWORDS.count { host.contains(it) || lower.contains(it) }
        val brandMisuse = !isIp && Brands.ALL.any { b -> registrable !in b.officialDomains && (host.split('.', '-').contains(b.token) || Brands.registrableLabel(host).contains(b.token)) }
        val urlLen = n.canonical.length
        return listOf(
            Feature("IP", "IP address used as host", if (isIp) 1.0 else 0.0, 1.6),
            Feature("USERINFO", "Login details in the address", if (n.userInfo != null) 1.0 else 0.0, 1.2),
            Feature("PUNY", "Punycode or non-ASCII host", if (labels.any { it.startsWith("xn--") } || n.displayHost.any { it.code > 127 }) 1.0 else 0.0, 1.0),
            Feature("SUBDOMAINS", "Several subdomains", min(subdomains, 5).toDouble() / 5.0, 1.2),
            Feature("HYPHENS", "Hyphens in the host", min(host.count { it == '-' }, 5).toDouble() / 5.0, 1.4),
            Feature("DIGITS", "Many digits in the host", if (digitRatio > 0.3 && !isIp) 1.0 else 0.0, 0.9),
            Feature("LENGTH", "Long address", min(maxOf(urlLen - 60, 0), 200).toDouble() / 200.0, 1.2),
            Feature("ENTROPY", "Random-looking host name", if (!isIp && shannon(Brands.registrableLabel(host)) > 3.6 && Brands.registrableLabel(host).length >= 10) 1.0 else 0.0, 0.9),
            Feature("KEYWORDS", "Credential-related words", min(keywordCount, 3).toDouble() / 3.0, 1.1),
            Feature("BRAND", "Brand name in an unrelated domain", if (brandMisuse) 1.0 else 0.0, 1.8),
            Feature("HTTP", "Unencrypted http", if (n.scheme == "http") 1.0 else 0.0, 0.4),
            Feature("PORT", "Unusual port", if (n.port != null) 1.0 else 0.0, 0.5),
            Feature("QUERYURL", "Address inside the query", if (Regex("(?i)=(https?%3a|https?:)").containsMatchIn(n.query ?: "")) 1.0 else 0.0, 0.9),
            Feature("TLD", "Domain ending often abused", if (host.substringAfterLast('.') in ABUSED_TLDS) 1.0 else 0.0, 0.7),
        )
    }

    private fun shannon(s: String): Double { if (s.isEmpty()) return 0.0; val c = s.groupingBy { it }.eachCount(); return -c.values.sumOf { v -> val p = v.toDouble() / s.length; p * ln(p) / ln(2.0) } }

    companion object {
        const val ID = "local-advisory-scorer"
        const val MODEL_DESCRIPTION = "Hand-weighted feature scorer: not a trained or evaluated machine-learning model and not threat intelligence."
        private const val BIAS = -3.4
        private val KEYWORDS = listOf("login", "signin", "verify", "secure", "account", "update", "password", "wallet", "confirm")
        private val ABUSED_TLDS = setOf("zip", "mov", "top", "xyz", "click", "country", "gq", "tk", "ml", "cf", "ga", "icu", "buzz", "cyou", "monster", "rest", "support")
    }
}
