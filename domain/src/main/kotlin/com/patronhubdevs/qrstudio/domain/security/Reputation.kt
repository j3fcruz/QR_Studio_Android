package com.patronhubdevs.qrstudio.domain.security

/**
 * Result of an optional, user-initiated lookup with an external reputation service.
 * Unlike [UrlInspection] findings, a [Checked] result IS third-party threat intelligence, with its source and time.
 */
sealed interface ReputationResult {
    data class Checked(val provider: String, val flagged: Boolean, val threatTypes: List<String>, val checkedAtEpochMs: Long) : ReputationResult
    data class Unavailable(val reason: String) : ReputationResult
    data class Failed(val message: String) : ReputationResult
}

/**
 * Blocking lookup; callers run it off the main thread. Implementations send the URL to a third party,
 * so [privacyNotice] must be shown to the user before the first call.
 */
interface ReputationProvider {
    val name: String
    val privacyNotice: String
    val isAvailable: Boolean
    fun check(url: String, apiKey: String): ReputationResult
}

/** Used in the offline build: no network code, no network permission. */
object NoReputationProvider : ReputationProvider {
    override val name = "None"
    override val privacyNotice = ""
    override val isAvailable = false
    override fun check(url: String, apiKey: String): ReputationResult =
        ReputationResult.Unavailable("This build has no online features.")
}
