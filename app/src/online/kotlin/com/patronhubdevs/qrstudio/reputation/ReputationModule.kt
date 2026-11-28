package com.patronhubdevs.qrstudio.reputation

import com.patronhubdevs.qrstudio.domain.security.ReputationProvider
import com.patronhubdevs.qrstudio.domain.shield.SecurityScanUseCase
import com.patronhubdevs.qrstudio.domain.shield.ShieldReputationProvider
import com.patronhubdevs.qrstudio.domain.shield.ShieldSettingsRepository

/** Online flavor: the "check the link first" step uses QR Shield's Web Risk engine, and only after the user's consent (see ShieldReputationProvider). */
object ReputationModule {
    fun provider(shield: SecurityScanUseCase, settings: ShieldSettingsRepository): ReputationProvider = ShieldReputationProvider(shield, settings)
}
