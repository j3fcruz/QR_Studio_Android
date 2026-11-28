package com.patronhubdevs.qrstudio.feature.scan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.library.LibraryRepository
import com.patronhubdevs.qrstudio.domain.payload.PayloadFactory
import com.patronhubdevs.qrstudio.domain.privacy.Sensitivity
import com.patronhubdevs.qrstudio.domain.privacy.SensitivityClassifier
import com.patronhubdevs.qrstudio.domain.payload.PayloadParser
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.scan.DetectedCode
import com.patronhubdevs.qrstudio.domain.scan.ScanDebouncer
import com.patronhubdevs.qrstudio.domain.scan.ScanMode
import com.patronhubdevs.qrstudio.domain.settings.AppSettings
import com.patronhubdevs.qrstudio.domain.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/** Decodes codes from an image the user picked with the Photo Picker (no storage permission involved). */
interface GalleryDecoder {
    /** @throws Exception if the image cannot be read. Returns an empty list when it contains no code. */
    suspend fun decode(uri: String): List<DetectedCode>
}

enum class ScanEvent { CODE_ACCEPTED }

data class ScanResultUi(val code: DetectedCode, val payload: QrPayload, val itemId: String?, val sensitivity: Sensitivity = Sensitivity.NONE) {
    /** Sensitive results are shown but NEVER saved automatically; saving them is an explicit, encrypted action. */
    val sensitive: Boolean get() = sensitivity.isSensitive
}

data class ScanUiState(
    val mode: ScanMode = ScanMode.SINGLE,
    val torch: Boolean = false,
    val zoom: Float = 0f,
    val hasFlash: Boolean = false,
    val result: ScanResultUi? = null,
    val recent: List<ScanResultUi> = emptyList(),
    val scanningEnabled: Boolean = true,
    val galleryBusy: Boolean = false,
    val message: String? = null,
)

class ScanViewModel(
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val gallery: GalleryDecoder,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val debouncer: ScanDebouncer = ScanDebouncer(),
) : ViewModel() {
    private val _state = MutableStateFlow(ScanUiState())
    val state: StateFlow<ScanUiState> = _state.asStateFlow()
    private val _events = MutableSharedFlow<ScanEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ScanEvent> = _events.asSharedFlow()

    @Volatile private var appSettings = AppSettings()
    private var modeInitialised = false

    init {
        viewModelScope.launch {
            settings.settings.collect { s ->
                appSettings = s
                if (!modeInitialised) { modeInitialised = true; _state.update { it.copy(mode = s.defaultScanMode) } }
            }
        }
    }

    /** Called with every detection from the camera, on the main thread. Never opens or executes anything. */
    fun onCodes(codes: List<DetectedCode>) {
        val st = _state.value
        if (st.mode == ScanMode.SINGLE && st.result != null) return
        for (code in codes) {
            if (!debouncer.shouldAccept(code)) continue
            accept(code)
            if (st.mode == ScanMode.SINGLE) break
        }
    }

    private fun accept(code: DetectedCode) {
        val payload = PayloadParser.parse(code.raw)
        val ui = ScanResultUi(code, payload, itemId = null, sensitivity = SensitivityClassifier.classify(code.raw, payload))
        _state.update { s ->
            if (s.mode == ScanMode.SINGLE) s.copy(result = ui, scanningEnabled = false)
            else s.copy(recent = (listOf(ui) + s.recent).take(MAX_RECENT))
        }
        if (appSettings.vibrateOnScan) _events.tryEmit(ScanEvent.CODE_ACCEPTED)
        // Ordinary history keeps working through the setting; anything sensitive waits for the user's explicit "Save securely".
        if (appSettings.autoSaveScans && !ui.sensitive) persist(ui)
    }

    /**
     * Stores [target] and only then marks it as saved, so the UI never claims "Saved" for a write that failed.
     * Sensitive items are encrypted by the repository; if encryption is unavailable the write fails and nothing is stored.
     */
    private fun persist(target: ScanResultUi) {
        val id = newId()
        val now = clock()
        val item = LibraryItem(
            id, ItemKind.SCANNED, target.code.raw, target.code.format, target.payload.type,
            SensitivityClassifier.safeTitle(target.code.raw, target.payload), now, now, sensitive = target.sensitive,
        )
        viewModelScope.launch {
            try {
                library.upsert(item)
                val saved = target.copy(itemId = id)
                _state.update { s -> s.copy(result = if (s.result === target) saved else s.result, recent = s.recent.map { if (it === target) saved else it }) }
            } catch (e: CancellationException) { throw e } catch (e: IllegalStateException) {
                post("This scan could not be saved: encryption is unavailable on this device, so it was not stored.")
            } catch (e: Exception) {
                post("This scan could not be saved to your library.")
            }
        }
    }

    /** Explicit save, for scans that were not saved automatically (always the case for sensitive ones). */
    fun save(target: ScanResultUi) {
        if (target.itemId != null) return
        persist(target)
    }

    /** Opens a continuous-mode entry in the result sheet without pausing the camera. */
    fun open(target: ScanResultUi) = _state.update { it.copy(result = target) }

    fun dismissResult() = _state.update { it.copy(result = null, scanningEnabled = true) }

    fun setMode(mode: ScanMode) = _state.update { it.copy(mode = mode, result = null, scanningEnabled = true) }
    fun toggleTorch() = _state.update { if (it.hasFlash) it.copy(torch = !it.torch) else it }
    fun setZoom(z: Float) = _state.update { it.copy(zoom = z.coerceIn(0f, 1f)) }
    fun onCameraReady(hasFlash: Boolean) = _state.update { it.copy(hasFlash = hasFlash, torch = it.torch && hasFlash) }
    fun onCameraError(message: String) = post(message)
    fun consumeMessage() = _state.update { it.copy(message = null) }
    fun clearRecent() = _state.update { it.copy(recent = emptyList()) }

    fun scanGallery(uri: String) {
        if (_state.value.galleryBusy) return
        _state.update { it.copy(galleryBusy = true) }
        viewModelScope.launch {
            val codes = try { gallery.decode(uri) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _state.update { it.copy(galleryBusy = false) }; post("That image could not be read."); return@launch
            }
            _state.update { it.copy(galleryBusy = false) }
            if (codes.isEmpty()) { post("No QR code or barcode was found in that image."); return@launch }
            if (_state.value.mode == ScanMode.SINGLE) accept(codes.first()) else codes.forEach { accept(it) }
        }
    }

    private fun post(message: String) = _state.update { it.copy(message = message) }

    private companion object { const val MAX_RECENT = 20 }
}
