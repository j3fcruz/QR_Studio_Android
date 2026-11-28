package com.patronhubdevs.qrstudio

import android.app.Application
import com.patronhubdevs.qrstudio.util.SafeLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.patronhubdevs.qrstudio.export.AndroidQrExporter

class QrStudioApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Shared images are temporary copies: never let them accumulate.
        AndroidQrExporter.clearShareCache(this)
        // Earlier versions stored scans in plaintext. Encrypt any that are sensitive; failures are logged without content.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try { container.data.library.encryptLegacySensitive() } catch (e: Exception) { SafeLog.error("secure_legacy", e) }
        }
    }
}
