package com.patronhubdevs.qrstudio.feature.shield

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.patronhubdevs.qrstudio.domain.library.LibraryFilter
import com.patronhubdevs.qrstudio.domain.library.LibraryRepository
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.shield.DomainBlocklistController
import com.patronhubdevs.qrstudio.domain.shield.DomainBlocklistImportOutcome
import com.patronhubdevs.qrstudio.domain.shield.DomainBlocklistMeta
import com.patronhubdevs.qrstudio.domain.shield.EndpointValidator
import com.patronhubdevs.qrstudio.domain.shield.FeedMeta
import com.patronhubdevs.qrstudio.domain.shield.FeedUpdateOutcome
import com.patronhubdevs.qrstudio.domain.shield.ImportOutcome
import com.patronhubdevs.qrstudio.domain.shield.NoDomainBlocklist
import com.patronhubdevs.qrstudio.domain.shield.ScanOptions
import com.patronhubdevs.qrstudio.domain.shield.SecurityScanResult
import com.patronhubdevs.qrstudio.domain.shield.SecurityScanUseCase
import com.patronhubdevs.qrstudio.domain.shield.ShieldSettings
import com.patronhubdevs.qrstudio.domain.shield.ShieldSettingsRepository
import com.patronhubdevs.qrstudio.domain.shield.ThreatFeedController
import com.patronhubdevs.qrstudio.domain.shield.UrlNormalizer
import com.patronhubdevs.qrstudio.domain.shield.Verdict
import com.patronhubdevs.qrstudio.domain.shield.WebRiskMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ShieldScreen { OVERVIEW, RESULT, SETTINGS }

data class ShieldRecent(val itemId: String, val label: String, val verdict: Verdict, val content: String = "") {
    /** The content can hold secrets, so it is never printed. */
    override fun toString() = "ShieldRecent(id=$itemId, verdict=$verdict)"
}

data class ShieldUiState(
    val screen: ShieldScreen = ShieldScreen.OVERVIEW,
    val input: String = "",
    val scanning: Boolean = false,
    val result: SecurityScanResult? = null,
    val settings: ShieldSettings = ShieldSettings(),
    val feedMeta: FeedMeta? = null,
    val feedBusy: Boolean = false,
    val domainMeta: DomainBlocklistMeta? = null,
    val domainBusy: Boolean = false,
    val onlineAvailable: Boolean = false,
    val canDownloadFeed: Boolean = false,
    val recent: List<ShieldRecent> = emptyList(),
    val proxyError: String? = null,
    val needsOnlineDisclosure: Boolean = false,
    val needsFeedDisclosure: Boolean = false,
    val message: String? = null,
) {
    /** The "Check online" action needs: an online build, the user's consent, and a configured way to reach Web Risk. */
    val onlineReady: Boolean get() = onlineAvailable && settings.onlineAllowed && settings.webRiskMode != WebRiskMode.OFF
}

/**
 * Presentation logic for the QR Shield tab. Nothing leaves the device unless the user has switched online checks on AND acknowledged the disclosure
 * (both are required by [ShieldSettings.onlineAllowed]); even then the automatic check after a scan is a separate, default-off switch.
 */
class QRShieldViewModel(
    private val shield: SecurityScanUseCase,
    private val settingsRepo: ShieldSettingsRepository,
    private val feed: ThreatFeedController,
    private val library: LibraryRepository,
    private val handoff: ShieldHandoff,
    private val onlineAvailable: Boolean,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = System::currentTimeMillis,
    private val domainList: DomainBlocklistController = NoDomainBlocklist,
) : ViewModel() {
    private val _state = MutableStateFlow(ShieldUiState(onlineAvailable = onlineAvailable, canDownloadFeed = feed.canDownload))
    val state: StateFlow<ShieldUiState> = _state.asStateFlow()
    private var scanJob: Job? = null
    private var previousScreen = ShieldScreen.OVERVIEW

    init {
        viewModelScope.launch { settingsRepo.settings.collect { s -> _state.update { it.copy(settings = s) } } }
        viewModelScope.launch { refreshFeed() }
        viewModelScope.launch { refreshDomain() }
        viewModelScope.launch {
            library.observeItems(LibraryFilter(category = PayloadType.URL)).collect { items ->
                val recent = withContext(computeDispatcher) {
                    items.filter { !it.unreadable }.take(RECENT).map { i ->
                        val label = if (i.sensitive) i.title else UrlNormalizer.normalize(i.content).displayHost.ifEmpty { i.title }
                        ShieldRecent(i.id, label, shield.quickLocal(i.content, _state.value.settings.classifierEnabled).verdict, i.content)
                    }
                }
                _state.update { it.copy(recent = recent) }
            }
        }
    }

    /** Called when the tab is shown: takes an address handed over from a scan, and refreshes the stored list if the user opted in and it is old. */
    fun onShown() {
        handoff.take()?.let { inspectUrl(it) }
        val s = _state.value
        if (s.canDownloadFeed && s.settings.phishTankFeedEnabled) viewModelScope.launch {
            val meta = feed.meta()
            if (meta == null || clock() - meta.updatedAtMs > AUTO_UPDATE_AFTER_MS) {
                when (val r = feed.update(force = false)) {
                    is FeedUpdateOutcome.Updated -> post("PhishTank list updated: ${r.entries} entries.")
                    is FeedUpdateOutcome.Failed -> post(r.reason)
                    else -> Unit
                }
                refreshFeed()
            }
        }
    }

    fun setInput(text: String) = _state.update { it.copy(input = text.take(MAX_INPUT)) }

    fun inspect() {
        val text = _state.value.input.trim()
        if (text.isEmpty()) { post("Type or paste an address to inspect."); return }
        inspectUrl(text)
    }

    fun inspectUrl(url: String) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            val s = _state.value.settings
            val online = onlineAvailable && s.onlineAllowed && s.autoCheckAfterScan && s.webRiskMode != WebRiskMode.OFF
            _state.update { it.copy(scanning = true, input = url.take(MAX_INPUT)) }
            val result = runScan(url, online, s)
            _state.update { it.copy(scanning = false, result = result, screen = ShieldScreen.RESULT) }
        }
    }

    /** The explicit "Check online" action. Without consent it asks for it instead of sending anything. */
    fun runOnlineChecks() {
        val st = _state.value
        val url = st.result?.url?.original ?: return
        when {
            !onlineAvailable -> post("This build has no online checks. Nothing is ever sent from it.")
            !st.settings.onlineAllowed -> _state.update { it.copy(needsOnlineDisclosure = true) }
            st.settings.webRiskMode == WebRiskMode.OFF -> { post("Choose how to reach Google Web Risk in Security settings first."); openSettings() }
            else -> {
                scanJob?.cancel()
                scanJob = viewModelScope.launch {
                    _state.update { it.copy(scanning = true) }
                    val result = runScan(url, true, st.settings)
                    _state.update { it.copy(scanning = false, result = result) }
                }
            }
        }
    }

    private suspend fun runScan(url: String, online: Boolean, s: ShieldSettings): SecurityScanResult = try {
        withContext(computeDispatcher) { shield.scan(url, ScanOptions(onlineAllowed = online, classifierEnabled = s.classifierEnabled)) }
    } catch (e: CancellationException) { throw e } catch (e: Exception) {
        // Cannot happen by design (the use case contains failures), but a scan must never take the screen down.
        withContext(computeDispatcher) { shield.scan("", ScanOptions(onlineAllowed = false)) }
    }

    fun back(): Boolean = when (_state.value.screen) {
        ShieldScreen.OVERVIEW -> false
        ShieldScreen.RESULT -> { _state.update { it.copy(screen = ShieldScreen.OVERVIEW) }; true }
        ShieldScreen.SETTINGS -> { _state.update { it.copy(screen = if (previousScreen == ShieldScreen.RESULT && it.result != null) ShieldScreen.RESULT else ShieldScreen.OVERVIEW) }; true }
    }

    fun openSettings() { previousScreen = _state.value.screen.takeIf { it != ShieldScreen.SETTINGS } ?: previousScreen; _state.update { it.copy(screen = ShieldScreen.SETTINGS) } }

    // ---- settings -------------------------------------------------------------------------------------------------------------------------------

    private fun edit(transform: (ShieldSettings) -> ShieldSettings) {
        viewModelScope.launch {
            try { settingsRepo.update(transform) } catch (e: CancellationException) { throw e }
            catch (e: IllegalStateException) { post("Could not save: encryption is unavailable on this device, so no credential was stored.") }
            catch (e: Exception) { post("The setting could not be saved.") }
        }
    }

    fun setOnlineEnabled(on: Boolean) {
        if (!on) { edit { it.copy(onlineChecksEnabled = false, autoCheckAfterScan = false) }; return }
        if (!onlineAvailable) { post("This build has no online checks."); return }
        if (!_state.value.settings.disclosureAcknowledged) _state.update { it.copy(needsOnlineDisclosure = true) } else edit { it.copy(onlineChecksEnabled = true) }
    }

    fun acknowledgeOnlineDisclosure() { _state.update { it.copy(needsOnlineDisclosure = false) }; edit { it.copy(onlineChecksEnabled = true, disclosureAcknowledged = true) } }
    fun dismissOnlineDisclosure() = _state.update { it.copy(needsOnlineDisclosure = false) }

    fun setAutoCheck(on: Boolean) {
        if (on && !_state.value.settings.onlineAllowed) { post("Turn on online checks first."); return }
        edit { it.copy(autoCheckAfterScan = on) }
    }

    fun setWebRiskMode(mode: WebRiskMode) = edit { it.copy(webRiskMode = mode) }

    fun setProxyUrl(url: String) {
        val trimmed = url.trim().take(200)
        val error = if (trimmed.isEmpty()) null else EndpointValidator.validateProxyUrl(trimmed)
        _state.update { it.copy(proxyError = error) }
        if (error == null) edit { it.copy(proxyUrl = trimmed) }
    }

    fun setProxyToken(token: String) = edit { it.copy(proxyToken = token.trim().take(200)) }
    fun setWebRiskApiKey(key: String) = edit { it.copy(webRiskApiKey = key.trim().take(200)) }

    fun setFeedEnabled(on: Boolean) {
        if (!on) { edit { it.copy(phishTankFeedEnabled = false) }; return }
        if (!feed.canDownload) { post("This build cannot download lists. You can still import a downloaded PhishTank file."); return }
        if (!_state.value.settings.phishTankFeedEnabled) _state.update { it.copy(needsFeedDisclosure = true) }
    }

    fun acknowledgeFeedDisclosure() {
        _state.update { it.copy(needsFeedDisclosure = false) }
        edit { it.copy(phishTankFeedEnabled = true) }
        updateFeed(force = false)
    }

    fun dismissFeedDisclosure() = _state.update { it.copy(needsFeedDisclosure = false) }
    fun setPhishTankKey(key: String) = edit { it.copy(phishTankAppKey = key.trim().take(128)) }
    fun setClassifierEnabled(on: Boolean) = edit { it.copy(classifierEnabled = on) }
    fun setAllowOverride(on: Boolean) = edit { it.copy(allowOverrideDangerous = on) }

    // ---- threat list ----------------------------------------------------------------------------------------------------------------------------

    fun updateFeed(force: Boolean) {
        val s = _state.value
        if (!s.canDownloadFeed) { post("This build cannot download lists. Import a downloaded PhishTank file instead."); return }
        viewModelScope.launch {
            if (!settingsRepo.settings.first().phishTankFeedEnabled && !force) { post("Turn on list updates first."); return@launch }
            _state.update { it.copy(feedBusy = true) }
            val msg = try {
                when (val r = feed.update(force)) {
                    is FeedUpdateOutcome.Updated -> "PhishTank list updated: ${r.entries} entries."
                    FeedUpdateOutcome.NotModified -> "The list is already up to date."
                    is FeedUpdateOutcome.TooSoon -> "Updates are limited to once every few hours. Try again later."
                    FeedUpdateOutcome.RateLimited -> "PhishTank is limiting requests right now. Try again later."
                    is FeedUpdateOutcome.Failed -> r.reason
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { "The update failed." }
            refreshFeed(); _state.update { it.copy(feedBusy = false, message = msg) }
        }
    }

    fun importFeed(uri: String) {
        viewModelScope.launch {
            _state.update { it.copy(feedBusy = true) }
            val msg = try {
                when (val r = feed.import(uri)) { is ImportOutcome.Imported -> "Imported ${r.entries} PhishTank entries."; is ImportOutcome.Rejected -> r.reason }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { "The file could not be imported." }
            refreshFeed(); _state.update { it.copy(feedBusy = false, message = msg) }
        }
    }

    fun clearFeed() { viewModelScope.launch { feed.clear(); refreshFeed(); post("The stored PhishTank list was deleted.") } }
    // ---- domain blocklist -----------------------------------------------------------------------------------------------------------------------

    fun importDomainList(uri: String) {
        viewModelScope.launch {
            _state.update { it.copy(domainBusy = true) }
            val msg = try {
                when (val r = domainList.import(uri)) {
                    is DomainBlocklistImportOutcome.Imported -> "Imported ${r.meta.entries} blocklist domains."
                    is DomainBlocklistImportOutcome.AlreadyInstalled -> "This blocklist is already installed."
                    is DomainBlocklistImportOutcome.Rejected -> r.reason
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { "The file could not be imported." }
            refreshDomain(); _state.update { it.copy(domainBusy = false, message = msg) }
        }
    }

    fun clearDomainList() { viewModelScope.launch { try { domainList.clear() } catch (e: CancellationException) { throw e } catch (e: Exception) { post("The blocklist could not be deleted."); return@launch }; refreshDomain(); post("The domain blocklist was deleted.") } }
    fun setBlockPornography(on: Boolean) = edit { it.copy(blockPornography = on) }
    fun setBlockGambling(on: Boolean) = edit { it.copy(blockGambling = on) }
    fun setBlockAdvertising(on: Boolean) = edit { it.copy(blockAdvertising = on) }
    fun setBlockTracking(on: Boolean) = edit { it.copy(blockTracking = on) }

    fun clearCache() { shield.clearCache(); post("Cached online answers were cleared.") }
    fun consumeMessage() = _state.update { it.copy(message = null) }

    private suspend fun refreshFeed() { val m = try { feed.meta() } catch (e: Exception) { null }; _state.update { it.copy(feedMeta = m) } }
    private suspend fun refreshDomain() { val m = try { domainList.meta() } catch (e: Exception) { null }; _state.update { it.copy(domainMeta = m) } }
    private fun post(m: String) = _state.update { it.copy(message = m) }

    private companion object { const val RECENT = 15; const val MAX_INPUT = 4096; const val AUTO_UPDATE_AFTER_MS = 24L * 3_600_000 }
}
