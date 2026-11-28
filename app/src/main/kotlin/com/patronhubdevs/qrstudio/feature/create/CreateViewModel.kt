package com.patronhubdevs.qrstudio.feature.create

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.patronhubdevs.qrstudio.domain.export.FileNames
import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.library.LibraryRepository
import com.patronhubdevs.qrstudio.domain.payload.BuildResult
import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel
import com.patronhubdevs.qrstudio.domain.payload.PayloadEncoder
import com.patronhubdevs.qrstudio.domain.payload.PayloadFactory
import com.patronhubdevs.qrstudio.domain.payload.PayloadParser
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.privacy.SensitivityClassifier
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat
import com.patronhubdevs.qrstudio.domain.settings.SettingsRepository
import com.patronhubdevs.qrstudio.export.LogoLoader
import com.patronhubdevs.qrstudio.export.QrExporter
import com.patronhubdevs.qrstudio.qr.LogoSpec
import com.patronhubdevs.qrstudio.qr.QrDesign
import com.patronhubdevs.qrstudio.qr.QrStyle
import com.patronhubdevs.qrstudio.qr.QrTooLargeException
import com.patronhubdevs.qrstudio.qr.ReadabilityLevel
import com.patronhubdevs.qrstudio.qr.ReadabilityReport
import com.patronhubdevs.qrstudio.qr.RenderedQr
import com.patronhubdevs.qrstudio.qr.StyleCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

sealed interface PreviewState {
    /** Nothing entered yet. */
    data object Idle : PreviewState
    data class Incomplete(val reason: String) : PreviewState
    data class Error(val message: String) : PreviewState
    class Ready(val image: RenderedQr, val report: ReadabilityReport, val text: String) : PreviewState
}

data class CreateUiState(
    val type: PayloadType = PayloadType.TEXT,
    val fields: Map<String, String> = emptyMap(),
    val touched: Set<String> = emptySet(),
    val fieldErrors: Map<String, String> = emptyMap(),
    val style: QrStyle = QrStyle(),
    val preview: PreviewState = PreviewState.Idle,
    val rendering: Boolean = false,
    val editingItemId: String? = null,
    val savedItemId: String? = null,
    val busy: Boolean = false,
    val message: String? = null,
) {
    /** Exports are blocked when the readability check FAILED; warnings are allowed but shown. */
    val canExport: Boolean get() = (preview as? PreviewState.Ready)?.report?.level.let { it != null && it != ReadabilityLevel.FAILED }
}

class CreateViewModel(
    private val library: LibraryRepository,
    private val settings: SettingsRepository,
    private val exporter: QrExporter,
    private val logoLoader: LogoLoader,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val previewDebounceMs: Long = 250L,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {
    private val _state = MutableStateFlow(CreateUiState())
    val state: StateFlow<CreateUiState> = _state.asStateFlow()

    private class Computed(val preview: PreviewState, val errors: Map<String, String>, val current: Pair<QrDesign, QrPayload>?)

    private var previewJob: Job? = null
    @Volatile private var current: Pair<QrDesign, QrPayload>? = null
    private var styleTouched = false
    private var loadedItemId: String? = null

    init {
        viewModelScope.launch {
            val s = settings.settings.first()
            if (!styleTouched && _state.value.editingItemId == null) {
                _state.update { it.copy(style = it.style.copy(errorCorrection = s.defaultErrorCorrection)) }
            }
        }
    }

    fun selectType(type: PayloadType) {
        if (type == _state.value.type) return
        previewJob?.cancel(); current = null
        _state.update { it.copy(type = type, fields = emptyMap(), touched = emptySet(), fieldErrors = emptyMap(), preview = PreviewState.Idle, rendering = false, savedItemId = null) }
    }

    fun setField(key: String, value: String) {
        _state.update { it.copy(fields = it.fields + (key to value), touched = it.touched + key, savedItemId = null) }
        schedulePreview()
    }

    fun setStyle(transform: (QrStyle) -> QrStyle) {
        styleTouched = true
        _state.update { it.copy(style = transform(it.style), savedItemId = null) }
        schedulePreview()
    }

    fun setLogo(uri: String) {
        viewModelScope.launch {
            val spec = try { logoLoader.load(uri, DEFAULT_LOGO_FRACTION) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            if (spec == null) { post("That image could not be used as a logo."); return@launch }
            var raised = false
            setStyle { s ->
                val ec = if (s.errorCorrection.ordinal < ErrorCorrectionLevel.Q.ordinal) { raised = true; ErrorCorrectionLevel.H } else s.errorCorrection
                s.copy(logo = spec, errorCorrection = ec)
            }
            if (raised) post("Error correction was raised to High to leave room for the logo.")
        }
    }

    fun setLogoFraction(fraction: Double) = setStyle { s ->
        val l = s.logo ?: return@setStyle s
        s.copy(logo = LogoSpec(l.width, l.height, l.argb, fraction.coerceIn(MIN_LOGO_FRACTION, MAX_LOGO_FRACTION), l.pngBytes))
    }

    fun clearLogo() = setStyle { it.copy(logo = null) }

    /** Opens an existing library item for editing (generated) or as a template (scanned: saving then creates a new item). */
    fun loadItem(id: String?) {
        if (id == null || id == loadedItemId) return
        loadedItemId = id
        viewModelScope.launch {
            val item = try { library.getItem(id) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            if (item == null) { post("That item no longer exists."); return@launch }
            if (item.unreadable) { post("This item is encrypted with a key that is not available on this device, so it cannot be opened."); return@launch }
            val payload = PayloadParser.parse(item.content)
            val decoded = if (item.kind == ItemKind.GENERATED) StyleCodec.decode(item.styleSpec) else null
            styleTouched = true
            previewJob?.cancel()
            _state.update {
                it.copy(
                    type = PayloadFactory.editableType(payload), fields = PayloadFactory.fieldsOf(payload), touched = emptySet(), fieldErrors = emptyMap(),
                    style = decoded?.style ?: it.style, editingItemId = if (item.kind == ItemKind.GENERATED) item.id else null, savedItemId = null,
                )
            }
            if (decoded != null && decoded.logoFraction > 0.0) post("Logos are not stored. Pick the logo again if you want it.")
            schedulePreview()
        }
    }

    private fun schedulePreview() {
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            delay(previewDebounceMs)
            _state.update { it.copy(rendering = true) }
            val snapshot = _state.value
            val result = withContext(computeDispatcher) { compute(snapshot) }
            current = result.current
            _state.update { it.copy(preview = result.preview, fieldErrors = result.errors, rendering = false) }
        }
    }

    private fun compute(s: CreateUiState): Computed = when (val r = PayloadFactory.build(s.type, s.fields)) {
        is BuildResult.Invalid -> Computed(
            if (s.touched.isEmpty()) PreviewState.Idle else PreviewState.Incomplete(r.issues.first().message),
            r.issues.filter { it.field in s.touched }.distinctBy { it.field }.associate { it.field to it.message },
            null,
        )
        is BuildResult.Valid -> {
            val text = PayloadEncoder.encode(r.payload)
            try {
                val design = QrDesign.create(text, s.style)
                Computed(PreviewState.Ready(design.render(PREVIEW_PX), design.verify(), text), emptyMap(), design to r.payload)
            } catch (e: QrTooLargeException) {
                Computed(PreviewState.Error(e.message ?: "This content cannot be encoded."), emptyMap(), null)
            }
        }
    }

    fun save() {
        viewModelScope.launch {
            val cur = current
            if (cur == null) { post("Complete the form first."); return@launch }
            val (design, payload) = cur
            try {
                val existing = _state.value.editingItemId?.let { library.getItem(it) }?.takeIf { it.kind == ItemKind.GENERATED }
                val now = clock()
                val id = existing?.id ?: newId()
                val title = existing?.takeIf { it.payloadType == payload.type }?.title ?: SensitivityClassifier.safeTitle(design.text, payload)
                library.upsert(
                    LibraryItem(id, ItemKind.GENERATED, design.text, BarcodeFormat.QR_CODE, payload.type, title, existing?.createdAt ?: now, now,
                        existing?.favorite ?: false, existing?.folderId, StyleCodec.encode(design.style),
                        sensitive = SensitivityClassifier.classify(design.text, payload).isSensitive),
                )
                _state.update { it.copy(editingItemId = id, savedItemId = id, message = "Saved to your library.") }
            } catch (e: CancellationException) { throw e } catch (e: IllegalStateException) {
                post("It could not be saved: this code contains sensitive content and encryption is unavailable on this device.")
            } catch (e: Exception) { post("It could not be saved. Please try again.") }
        }
    }

    fun exportPng(sizePx: Int) = export { d -> exporter.savePng(d.render(sizePx.coerceIn(128, 4096)), fileBase()) }

    fun exportSvg() = export { d ->
        val svg = d.toSvg(1024)
        val where = exporter.saveSvg(svg.svg, fileBase())
        if (d.style.logo != null && !svg.logoEmbedded) "$where (the logo is not included in SVG files)" else where
    }

    fun share() {
        guardedExport { d -> exporter.sharePng(d.render(1024), fileBase()); null }
    }

    private fun export(block: suspend (QrDesign) -> String) = guardedExport { d -> "Saved to " + block(d) }

    private fun guardedExport(block: suspend (QrDesign) -> String?) {
        viewModelScope.launch {
            val ready = _state.value.preview as? PreviewState.Ready
            val cur = current
            if (ready == null || cur == null) { post("Complete the form first."); return@launch }
            if (ready.report.level == ReadabilityLevel.FAILED) {
                post("This design failed the readability check, so exporting is disabled. Adjust the colours, styles or logo.")
                return@launch
            }
            _state.update { it.copy(busy = true) }
            val msg = try {
                withContext(computeDispatcher) { block(cur.first) }
            } catch (e: CancellationException) { throw e }
            catch (e: java.io.IOException) { "The file could not be saved." }
            catch (e: SecurityException) { "The app was not allowed to save the file." }
            catch (e: Exception) { "That did not work. Please try again." }
            _state.update { it.copy(busy = false, message = msg ?: it.message) }
        }
    }

    private fun fileBase(): String = FileNames.sanitize(current?.second?.let(PayloadFactory::defaultTitle).orEmpty())

    fun consumeMessage() = _state.update { it.copy(message = null) }

    private fun post(message: String) = _state.update { it.copy(message = message) }

    companion object {
        const val PREVIEW_PX = 720
        const val DEFAULT_LOGO_FRACTION = 0.18
        const val MIN_LOGO_FRACTION = 0.05
        const val MAX_LOGO_FRACTION = 0.30
    }
}
