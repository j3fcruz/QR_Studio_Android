package com.patronhubdevs.qrstudio.reputation

import com.patronhubdevs.qrstudio.domain.security.NoReputationProvider
import com.patronhubdevs.qrstudio.domain.security.ReputationProvider
import com.patronhubdevs.qrstudio.domain.shield.SecurityScanUseCase
import com.patronhubdevs.qrstudio.domain.shield.ShieldSettingsRepository

/** Offline flavor: no network code and no network permission. The UI hides every online control. */
object ReputationModule {
    @Suppress("UNUSED_PARAMETER")
    fun provider(shield: SecurityScanUseCase, settings: ShieldSettingsRepository): ReputationProvider = NoReputationProvider
}
