package com.patronhubdevs.qrstudio.feature.common

import com.patronhubdevs.qrstudio.domain.security.ReputationResult
import com.patronhubdevs.qrstudio.domain.security.RiskLevel
import com.patronhubdevs.qrstudio.domain.security.Severity
import com.patronhubdevs.qrstudio.domain.security.UrlInspection
import com.patronhubdevs.qrstudio.domain.shield.OpenPolicy
import com.patronhubdevs.qrstudio.domain.shield.Strength
import com.patronhubdevs.qrstudio.domain.shield.ThreatAssessment
import com.patronhubdevs.qrstudio.domain.shield.Verdict

enum class LinkRecommendation { CHECK_ONLINE_FIRST, VERIFY_MANUALLY, DO_NOT_OPEN }

/** What the UI may offer for a link once QR Shield has assessed it. */
enum class LinkGate { OPEN_WITH_PERMISSION, BLOCKED, OVERRIDABLE_BLOCK, NEVER }

/** Everything the "before you open it" dialog says, decided in one testable place. */
data class LinkWarning(
    val headline: String,
    val reasons: List<String>,
    val generalWarning: String,
    val recommendation: LinkRecommendation,
    val recommendationText: String,
    /** Label of the (deliberately secondary) button that opens the link. */
    val openLabel: String,
    /** True for high-risk links and links a reputation service reports as unsafe. */
    val severe: Boolean,
    /** False for addresses that must never be opened from a scan (dangerous schemes, non-web links). */
    val openAllowed: Boolean,
)

/**
 * Permission and warning rules for opening a link found in a scanned code.
 *  - EVERY link needs the user's explicit permission first, including links with no warnings: a QR code is untrusted input.
 *  - After the user agrees, a warning is shown and the safer choice is the default.
 *  - The recommended safer step is checking the link first. That sends the link to a third party, so it is only ever offered and
 *    never done automatically (and it is unavailable in the offline build).
 */
object LinkOpenPolicy {
    const val GENERAL_WARNING = "Anyone can put any link in a QR code. Opening it leaves this app, and a dishonest page can steal passwords or payment details or push unwanted downloads."

    fun requiresPermission(kind: ActionKind): Boolean = kind == ActionKind.OPEN_LINK

    /**
     * Dangerous (confirmed) links stay blocked unless the user switched on the explicit override setting, and even then the open flow shows the strongest warning.
     * Non-web or dangerous-scheme addresses are never opened from a scan. With no assessment the existing rules apply unchanged.
     */
    fun gate(assessment: ThreatAssessment?, allowOverrideDangerous: Boolean): LinkGate = when (assessment?.openPolicy) {
        OpenPolicy.NEVER -> LinkGate.NEVER
        // A blocked CATEGORY (pornography, gambling, ...) is a user policy, not a threat finding: the "open dangerous links" switch must not unlock it.
        // The way to open such a link is to turn that category off in QR Shield settings.
        OpenPolicy.BLOCKED_BY_DEFAULT -> if (allowOverrideDangerous && assessment?.verdict != Verdict.CATEGORY_BLOCKED) LinkGate.OVERRIDABLE_BLOCK else LinkGate.BLOCKED
        else -> LinkGate.OPEN_WITH_PERMISSION
    }

    fun warning(inspection: UrlInspection, reputationAvailable: Boolean, reputation: ReputationResult?, assessment: ThreatAssessment? = null): LinkWarning {
        val checked = reputation as? ReputationResult.Checked
        val flagged = checked?.flagged == true
        val shieldDangerous = assessment?.verdict == Verdict.DANGEROUS
        val shieldSuspicious = assessment?.verdict == Verdict.SUSPICIOUS
        val reasons = (if (assessment != null) (if (shieldDangerous) assessment.explanations.take(1) else emptyList()) + assessment.indicators.filter { it.strength != Strength.WEAK }.map { "${it.title}: ${it.explanation}" }
            else inspection.findings.filter { it.severity != Severity.INFO }.sortedByDescending { it.severity.ordinal }.map { it.message }).take(MAX_REASONS).toMutableList()
        if (checked != null && flagged) reasons.add(0, "${checked.provider} reports this link as unsafe (${checked.threatTypes.joinToString().lowercase().replace('_', ' ')}).")

        val headline = when {
            shieldDangerous -> "Do not open this link: QR Shield found a confirmed threat."
            shieldSuspicious -> "QR Shield found warning signs: this link is suspicious."
            flagged -> "Do not open this link: a reputation service reports it as unsafe."
            inspection.risk == RiskLevel.HIGH_RISK -> "This link looks dangerous."
            inspection.risk == RiskLevel.CAUTION -> "This link has warning signs."
            else -> "Our checks found no warnings. That does not prove the link is safe."
        }
        val (recommendation, text) = when {
            flagged || shieldDangerous -> LinkRecommendation.DO_NOT_OPEN to "Recommended: do not open it."
            reputationAvailable && reputation == null ->
                LinkRecommendation.CHECK_ONLINE_FIRST to "Recommended: check the link with an online reputation service before opening it. Only the link is sent, and only if you agree."
            reputationAvailable && checked != null ->
                LinkRecommendation.VERIFY_MANUALLY to "The service has no unsafe listing for this exact link. That is not a guarantee: compare the address with where you expected to go."
            reputationAvailable ->
                LinkRecommendation.VERIFY_MANUALLY to "The online check could not be completed. Compare the address with where you expected to go."
            else ->
                LinkRecommendation.VERIFY_MANUALLY to "Recommended: compare the address with where you expected to go. This build cannot check links online, so do not enter passwords or payment details on a page you reached from a code you do not trust."
        }
        val severe = flagged || shieldDangerous || inspection.risk == RiskLevel.HIGH_RISK
        val openLabel = when {
            severe -> "Open anyway (high risk)"
            inspection.risk == RiskLevel.CAUTION || shieldSuspicious -> "Open anyway"
            else -> "Open link"
        }
        return LinkWarning(headline, reasons, GENERAL_WARNING, recommendation, text, openLabel, severe, inspection.canOpenInBrowser)
    }

    private const val MAX_REASONS = 4
}
