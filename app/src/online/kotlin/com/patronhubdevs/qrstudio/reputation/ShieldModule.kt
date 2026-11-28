package com.patronhubdevs.qrstudio.reputation

import com.patronhubdevs.qrstudio.domain.shield.HttpTransport

/** Online flavor: the single HTTPS transport used by the Web Risk client and the PhishTank list downloader. */
object ShieldModule {
    const val ONLINE_AVAILABLE = true
    fun transport(): HttpTransport? = HttpsTransport()
}
