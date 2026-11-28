package com.patronhubdevs.qrstudio.reputation

import com.patronhubdevs.qrstudio.domain.shield.HttpTransport

/** Offline flavor: there is no transport at all, so no online engine or downloader can even be constructed. */
object ShieldModule {
    const val ONLINE_AVAILABLE = false
    fun transport(): HttpTransport? = null
}
