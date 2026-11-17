package com.patronhubdevs.qrstudio.reputation

import com.patronhubdevs.qrstudio.domain.security.ReputationProvider

/** Online flavor: reputation lookups exist, but only run after an explicit user confirmation (see ReputationController). */
object ReputationModule {
    fun provider(): ReputationProvider = SafeBrowsingProvider()
}
