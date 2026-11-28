package com.patronhubdevs.qrstudio.feature

import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat
import com.patronhubdevs.qrstudio.domain.scan.DetectedCode
import com.patronhubdevs.qrstudio.domain.scan.ScanDebouncer
import com.patronhubdevs.qrstudio.domain.scan.ScanMode
import com.patronhubdevs.qrstudio.domain.settings.AppSettings
import com.patronhubdevs.qrstudio.fakes.FakeGalleryDecoder
import com.patronhubdevs.qrstudio.fakes.FakeLibraryRepository
import com.patronhubdevs.qrstudio.fakes.FakeSettingsRepository
import com.patronhubdevs.qrstudio.feature.scan.ScanEvent
import com.patronhubdevs.qrstudio.feature.scan.ScanViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScanViewModelTest {
    private val library = FakeLibraryRepository()
    private val settings = FakeSettingsRepository()
    private val gallery = FakeGalleryDecoder()
    private var now = 1_000L
    private var ids = 0
    private lateinit var vm: ScanViewModel

    private val url = DetectedCode("https://example.com/a", BarcodeFormat.QR_CODE)
    private val wifi = DetectedCode("WIFI:T:WPA;S:Net;P:12345678;;", BarcodeFormat.QR_CODE)
    private val ean = DetectedCode("4006381333931", BarcodeFormat.EAN_13)

    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()); vm = newVm() }
    @After fun tearDown() = Dispatchers.resetMain()

    private fun newVm() = ScanViewModel(settings, library, gallery, { now }, { "id-${ids++}" }, ScanDebouncer(2_000) { now })

    @Test fun singleMode_firstCodeBecomesTheResult_isParsed_andSavedAsScanned() {
        vm.onCodes(listOf(url, wifi))
        val s = vm.state.value
        assertEquals(PayloadType.URL, s.result!!.payload.type); assertFalse(s.scanningEnabled)
        val item = library.items.value.single()
        assertEquals(ItemKind.SCANNED, item.kind); assertEquals(url.raw, item.content); assertEquals(BarcodeFormat.QR_CODE, item.format); assertEquals(s.result!!.itemId, item.id)
    }

    @Test fun singleMode_ignoresCodesWhileAResultIsShown_andResumesOnDismiss() {
        vm.onCodes(listOf(url)); vm.onCodes(listOf(wifi))
        assertEquals(url.raw, vm.state.value.result!!.code.raw); assertEquals(1, library.items.value.size)
        vm.dismissResult()
        assertNull(vm.state.value.result); assertTrue(vm.state.value.scanningEnabled)
        now += 5_000; vm.onCodes(listOf(wifi))
        assertEquals(PayloadType.WIFI, vm.state.value.result!!.payload.type)
    }

    @Test fun autoSaveOff_savesOnlyWhenAsked() {
        settings.settings.let { }; kotlinx.coroutines.runBlocking { settings.update { it.copy(autoSaveScans = false) } }
        vm.onCodes(listOf(url))
        assertTrue(library.items.value.isEmpty()); assertNull(vm.state.value.result!!.itemId)
        vm.save(vm.state.value.result!!)
        assertEquals(1, library.items.value.size); assertEquals(library.items.value.single().id, vm.state.value.result!!.itemId)
        vm.save(vm.state.value.result!!); assertEquals("saving twice must not duplicate", 1, library.items.value.size)
    }

    @Test fun continuousMode_collectsRecent_andDebouncesTheSameCode() {
        vm.setMode(ScanMode.CONTINUOUS)
        vm.onCodes(listOf(url, ean)); vm.onCodes(listOf(url)); now += 500; vm.onCodes(listOf(url))
        assertEquals(listOf(ean.raw, url.raw), vm.state.value.recent.map { it.code.raw })
        assertNull(vm.state.value.result); assertTrue(vm.state.value.scanningEnabled)
        now += 3_000; vm.onCodes(listOf(url))
        assertEquals(3, vm.state.value.recent.size); assertEquals(3, library.items.value.size)
    }

    @Test fun recentListIsBounded() {
        vm.setMode(ScanMode.CONTINUOUS)
        repeat(30) { vm.onCodes(listOf(DetectedCode("code-$it", BarcodeFormat.CODE_128))) }
        assertEquals(20, vm.state.value.recent.size); assertEquals("code-29", vm.state.value.recent.first().code.raw)
    }

    @Test fun malformedStructuredContentIsStillShown_asMalformed_neverCrashes() {
        vm.onCodes(listOf(DetectedCode("WIFI:T:WPA;P:x;;", BarcodeFormat.QR_CODE)))
        assertTrue(vm.state.value.result!!.payload is QrPayload.Malformed)
    }

    @Test fun dangerousSchemeIsShownAsAUrlResult_withoutAnyOpenAction() {
        vm.onCodes(listOf(DetectedCode("javascript:alert(1)", BarcodeFormat.QR_CODE)))
        assertEquals(PayloadType.URL, vm.state.value.result!!.payload.type)
    }

    @Test fun hapticEventOnlyWhenEnabled() {
        val events = ArrayList<ScanEvent>()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        scope.launch { vm.events.collect { events += it } }
        vm.onCodes(listOf(url)); assertEquals(listOf(ScanEvent.CODE_ACCEPTED), events)
        vm.dismissResult(); now += 5_000
        kotlinx.coroutines.runBlocking { settings.update { it.copy(vibrateOnScan = false) } }
        vm.onCodes(listOf(wifi)); assertEquals(1, events.size)
    }

    @Test fun defaultScanModeComesFromSettings() {
        val s = FakeSettingsRepository(AppSettings(defaultScanMode = ScanMode.CONTINUOUS))
        assertEquals(ScanMode.CONTINUOUS, ScanViewModel(s, library, gallery).state.value.mode)
    }

    @Test fun torchRequiresAFlashUnit_andZoomIsClamped() {
        vm.toggleTorch(); assertFalse(vm.state.value.torch)
        vm.onCameraReady(true); vm.toggleTorch(); assertTrue(vm.state.value.torch)
        vm.onCameraReady(false); assertFalse(vm.state.value.torch)
        vm.setZoom(7f); assertEquals(1f, vm.state.value.zoom, 0f); vm.setZoom(-1f); assertEquals(0f, vm.state.value.zoom, 0f)
    }

    @Test fun gallery_success_noCode_andFailure() {
        gallery.result = listOf(url); vm.scanGallery("content://x")
        assertEquals(PayloadType.URL, vm.state.value.result!!.payload.type); assertFalse(vm.state.value.galleryBusy)
        vm.dismissResult()
        gallery.result = emptyList(); vm.scanGallery("content://y")
        assertTrue(vm.state.value.message!!.contains("No QR code")); vm.consumeMessage(); assertNull(vm.state.value.message)
        gallery.error = java.io.IOException("boom"); vm.scanGallery("content://z")
        assertTrue(vm.state.value.message!!.contains("could not be read")); assertFalse(vm.state.value.galleryBusy)
    }

    @Test fun gallery_inContinuousMode_addsEveryCode() {
        vm.setMode(ScanMode.CONTINUOUS); gallery.result = listOf(url, wifi, ean); vm.scanGallery("content://x")
        assertEquals(3, vm.state.value.recent.size)
    }

    @Test fun libraryFailure_isReportedNotThrown() {
        library.failUpserts = true; vm.onCodes(listOf(url))
        assertTrue(vm.state.value.message!!.contains("could not be saved")); assertEquals(PayloadType.URL, vm.state.value.result!!.payload.type)
    }

    @Test fun continuousMode_canOpenARecentEntry_withoutPausingTheCamera() {
        vm.setMode(ScanMode.CONTINUOUS); vm.onCodes(listOf(url))
        vm.open(vm.state.value.recent.single())
        assertEquals(url.raw, vm.state.value.result!!.code.raw); assertTrue(vm.state.value.scanningEnabled)
        vm.dismissResult(); assertNull(vm.state.value.result)
    }

    private val otp = DetectedCode("otpauth://totp/Example:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=Example", BarcodeFormat.QR_CODE)
    private val coin = DetectedCode("bitcoin:bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq?amount=0.1", BarcodeFormat.QR_CODE)
    private val tokenLink = DetectedCode("https://api.example.com/cb?token=abc123secret", BarcodeFormat.QR_CODE)

    @Test fun sensitiveScans_areShownButNeverSavedAutomatically_evenWithAutoSaveOn() {
        assertTrue(vm.state.value.mode == ScanMode.SINGLE && kotlinx.coroutines.runBlocking { settings.settings.let { true } })
        for (c in listOf(wifi, otp, coin, tokenLink)) {
            now += 5_000; vm.dismissResult(); vm.onCodes(listOf(c))
            val r = vm.state.value.result!!
            assertTrue("${c.raw} should be sensitive", r.sensitive); assertNull("not saved", r.itemId)
        }
        assertTrue("nothing may be persisted without an explicit choice", library.items.value.isEmpty())
    }

    @Test fun ordinaryHistoryStillWorks_whileSensitiveScansAreHeldBack() {
        vm.onCodes(listOf(url)); vm.dismissResult(); now += 5_000; vm.onCodes(listOf(otp))
        assertEquals(listOf(url.raw), library.items.value.map { it.content }); assertFalse(library.items.value.single().sensitive)
    }

    @Test fun savingASensitiveScan_needsAnExplicitAction_andIsMarkedSensitiveWithASafeTitle() {
        vm.onCodes(listOf(otp)); vm.save(vm.state.value.result!!)
        val item = library.items.value.single()
        assertTrue(item.sensitive); assertEquals("One-time-password code", item.title); assertEquals(otp.raw, item.content); assertEquals(ItemKind.SCANNED, item.kind)
        assertEquals(item.id, vm.state.value.result!!.itemId)
        for (secret in listOf("JBSWY3DPEHPK3PXP", "alice")) assertFalse("title must not leak $secret", item.title.contains(secret))
        vm.save(vm.state.value.result!!); assertEquals("a second tap must not duplicate", 1, library.items.value.size)
    }

    @Test fun savingAWifiPasswordScan_isSensitive_andTitleHasNoPassword() {
        vm.onCodes(listOf(wifi)); vm.save(vm.state.value.result!!)
        val item = library.items.value.single()
        assertTrue(item.sensitive); assertEquals("Wi-Fi: Net", item.title); assertFalse(item.title.contains("12345678"))
    }

    @Test fun continuousMode_neverPersistsSensitiveScans_butKeepsThemInMemoryForTheSession() {
        vm.setMode(ScanMode.CONTINUOUS); vm.onCodes(listOf(url, otp, wifi))
        assertEquals(3, vm.state.value.recent.size); assertEquals(listOf(url.raw), library.items.value.map { it.content })
        val chip = vm.state.value.recent.first { it.sensitive }
        vm.save(chip)
        assertEquals(2, library.items.value.size); assertTrue(library.items.value.any { it.sensitive })
        assertEquals(chip.code.raw, vm.state.value.recent.first { it.code == chip.code }.code.raw)
    }

    @Test fun galleryScansOfSensitiveCodes_followTheSameRule() {
        gallery.result = listOf(otp); vm.scanGallery("content://x")
        assertTrue(vm.state.value.result!!.sensitive); assertTrue(library.items.value.isEmpty())
    }

    @Test fun aFailedSensitiveSave_isNeverReportedAsSaved() {
        vm.onCodes(listOf(otp)); library.failUpserts = true
        vm.save(vm.state.value.result!!)
        assertNull(vm.state.value.result!!.itemId); assertTrue(vm.state.value.message!!.contains("could not be saved")); assertTrue(library.items.value.isEmpty())
    }

    @Test fun autoSaveOffStillHoldsEverythingBack() {
        kotlinx.coroutines.runBlocking { settings.update { it.copy(autoSaveScans = false) } }
        vm.onCodes(listOf(url)); assertTrue(library.items.value.isEmpty())
    }

    @Test fun cameraErrorsSurfaceAsMessages() { vm.onCameraError("Camera unavailable"); assertEquals("Camera unavailable", vm.state.value.message) }
}
