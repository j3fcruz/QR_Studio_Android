package com.patronhubdevs.qrstudio.domain.shield

import com.patronhubdevs.qrstudio.domain.security.ReputationProvider
import com.patronhubdevs.qrstudio.domain.security.ReputationResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** Lets the existing "check the link first" step of the open-link flow use QR Shield's Web Risk engine instead of a second, separate integration. */
class ShieldReputationProvider(private val scan: SecurityScanUseCase, private val settings: ShieldSettingsRepository) : ReputationProvider {
    override val name = "QR Shield (Google Web Risk)"
    override val privacyNotice = ShieldDisclosure.ONLINE_TEXT
    override val isAvailable: Boolean = true

    /** Blocking by contract; callers run it off the main thread. [apiKey] is ignored: credentials live in QR Shield settings. */
    override fun check(url: String, apiKey: String): ReputationResult = runBlocking {
        val s = settings.settings.first()
        if (!s.onlineAllowed) return@runBlocking ReputationResult.Unavailable("Online checks are off. Turn them on in QR Shield settings (this sends the link to Google Web Risk).")
        val r = scan.scan(url, ScanOptions(onlineAllowed = true, classifierEnabled = s.classifierEnabled))
        val wr = r.engineResults.firstOrNull { it.engineId == WebRiskEngine.ID } ?: return@runBlocking ReputationResult.Unavailable("Google Web Risk is not available.")
        when (wr.outcome) {
            Outcome.THREAT_CONFIRMED -> ReputationResult.Checked(name, true, wr.threatTypes, r.scannedAtMs)
            Outcome.NOTHING_FOUND -> ReputationResult.Checked(name, false, emptyList(), r.scannedAtMs)
            else -> ReputationResult.Unavailable(wr.detail.ifEmpty { "The check could not be completed." })
        }
    }
}
