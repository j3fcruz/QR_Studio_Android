package com.patronhubdevs.qrstudio.reputation

import com.patronhubdevs.qrstudio.domain.security.NoReputationProvider
import com.patronhubdevs.qrstudio.domain.security.ReputationProvider

/** Offline flavor: no network code and no network permission. The UI hides every reputation control. */
object ReputationModule {
    fun provider(): ReputationProvider = NoReputationProvider
}
