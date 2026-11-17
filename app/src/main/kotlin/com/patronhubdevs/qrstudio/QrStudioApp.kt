package com.patronhubdevs.qrstudio

import android.app.Application
import com.patronhubdevs.qrstudio.export.AndroidQrExporter

class QrStudioApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Shared images are temporary copies: never let them accumulate.
        AndroidQrExporter.clearShareCache(this)
    }
}
