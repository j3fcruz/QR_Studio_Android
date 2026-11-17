package com.patronhubdevs.qrstudio

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.patronhubdevs.qrstudio.data.DataModule
import com.patronhubdevs.qrstudio.domain.security.ReputationProvider
import com.patronhubdevs.qrstudio.export.AndroidLogoLoader
import com.patronhubdevs.qrstudio.export.AndroidQrExporter
import com.patronhubdevs.qrstudio.feature.create.CreateViewModel
import com.patronhubdevs.qrstudio.feature.library.LibraryViewModel
import com.patronhubdevs.qrstudio.feature.scan.MlKitGalleryDecoder
import com.patronhubdevs.qrstudio.feature.scan.ScanViewModel
import com.patronhubdevs.qrstudio.feature.settings.SettingsViewModel
import com.patronhubdevs.qrstudio.reputation.ReputationModule

/** Manual dependency injection: small enough that a DI framework would only add build complexity and reflection. */
class AppContainer(context: Context) {
    private val app = context.applicationContext
    val data = DataModule(app)
    val reputation: ReputationProvider = ReputationModule.provider()
    private val exporter = AndroidQrExporter(app)
    private val logoLoader = AndroidLogoLoader(app)
    private val galleryDecoder = MlKitGalleryDecoder(app)

    val settingsRepository get() = data.settings

    fun scanFactory(): ViewModelProvider.Factory = viewModelFactory {
        initializer { ScanViewModel(data.settings, data.library, galleryDecoder) }
    }

    fun createFactory(): ViewModelProvider.Factory = viewModelFactory {
        initializer { CreateViewModel(data.library, data.settings, exporter, logoLoader) }
    }

    fun libraryFactory(): ViewModelProvider.Factory = viewModelFactory {
        initializer { LibraryViewModel(data.library) }
    }

    fun settingsFactory(): ViewModelProvider.Factory = viewModelFactory {
        initializer { SettingsViewModel(data.settings, data.library, data.backup) }
    }
}
