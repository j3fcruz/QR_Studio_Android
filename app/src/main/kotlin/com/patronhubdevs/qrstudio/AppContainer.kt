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
import com.patronhubdevs.qrstudio.domain.shield.DomainBlocklistEngine
import com.patronhubdevs.qrstudio.domain.shield.DomainBlocklistStore
import com.patronhubdevs.qrstudio.domain.shield.FeatureUrlClassifier
import com.patronhubdevs.qrstudio.domain.shield.PhishTankFeedEngine
import com.patronhubdevs.qrstudio.domain.shield.PhishTankFeedUpdater
import com.patronhubdevs.qrstudio.domain.shield.SecurityScanUseCase
import com.patronhubdevs.qrstudio.domain.shield.ThreatFeedStore
import com.patronhubdevs.qrstudio.domain.shield.UrlHeuristicAnalyzer
import com.patronhubdevs.qrstudio.domain.shield.WebRiskConfig
import com.patronhubdevs.qrstudio.domain.shield.WebRiskEngine
import com.patronhubdevs.qrstudio.feature.shield.QRShieldViewModel
import com.patronhubdevs.qrstudio.feature.shield.ShieldDomainBlocklistController
import com.patronhubdevs.qrstudio.feature.shield.ShieldFeedController
import com.patronhubdevs.qrstudio.feature.shield.ShieldHandoff
import com.patronhubdevs.qrstudio.reputation.ReputationModule
import com.patronhubdevs.qrstudio.reputation.ShieldModule
import kotlinx.coroutines.flow.first
import java.io.File

/** Manual dependency injection: small enough that a DI framework would only add build complexity and reflection. */
class AppContainer(context: Context) {
    private val app = context.applicationContext
    val data = DataModule(app)
    val shieldHandoff = ShieldHandoff()
    private val feedStore = ThreatFeedStore(File(app.filesDir, "threat-intel/phishtank.bin"))
    private val domainStore = DomainBlocklistStore(File(app.filesDir, "threat-intel/domain-blocklist.dbl"))
    private val domainController = ShieldDomainBlocklistController(app.contentResolver, domainStore)
    private val transport = ShieldModule.transport() // null in the offline flavor: no online engine or downloader can exist there

    /** QR Shield: local engines always; the Web Risk engine only where a transport exists (online flavor), and it still runs only with the user's consent. */
    val shield: SecurityScanUseCase = SecurityScanUseCase(buildList {
        add(UrlHeuristicAnalyzer()); add(FeatureUrlClassifier()); add(PhishTankFeedEngine(feedStore)); add(DomainBlocklistEngine(domainStore, { data.shieldSettings.settings.first().domainBlockPolicy }))
        transport?.let { t ->
            add(WebRiskEngine(t, { data.shieldSettings.settings.first().let { s -> WebRiskConfig(s.webRiskMode, s.proxyUrl, s.proxyToken, s.webRiskApiKey) } }, userAgent = "PatronHubDevs-QRStudio/${BuildConfig.VERSION_NAME}"))
        }
    })
    private val feedController = ShieldFeedController(
        app.contentResolver, feedStore,
        transport?.let { PhishTankFeedUpdater(it, feedStore, File(app.cacheDir, "threat-intel"), { data.shieldSettings.settings.first().phishTankAppKey }) },
    )
    val reputation: ReputationProvider = ReputationModule.provider(shield, data.shieldSettings)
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

    fun shieldFactory(): ViewModelProvider.Factory = viewModelFactory {
        initializer { QRShieldViewModel(shield, data.shieldSettings, feedController, data.library, shieldHandoff, ShieldModule.ONLINE_AVAILABLE, domainList = domainController) }
    }

    fun settingsFactory(): ViewModelProvider.Factory = viewModelFactory {
        initializer { SettingsViewModel(data.settings, data.library, data.backup) }
    }
}
