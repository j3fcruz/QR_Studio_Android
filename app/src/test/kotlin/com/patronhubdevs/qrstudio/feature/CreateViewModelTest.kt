package com.patronhubdevs.qrstudio.feature

import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel
import com.patronhubdevs.qrstudio.domain.payload.Fields
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat
import com.patronhubdevs.qrstudio.domain.settings.AppSettings
import com.patronhubdevs.qrstudio.fakes.FakeLibraryRepository
import com.patronhubdevs.qrstudio.fakes.FakeLogoLoader
import com.patronhubdevs.qrstudio.fakes.FakeQrExporter
import com.patronhubdevs.qrstudio.fakes.FakeSettingsRepository
import com.patronhubdevs.qrstudio.feature.create.CreateViewModel
import com.patronhubdevs.qrstudio.feature.create.PreviewState
import com.patronhubdevs.qrstudio.qr.CornerStyle
import com.patronhubdevs.qrstudio.qr.DotStyle
import com.patronhubdevs.qrstudio.qr.QrStyle
import com.patronhubdevs.qrstudio.qr.ReadabilityLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CreateViewModelTest {
    private val library = FakeLibraryRepository()
    private val settings = FakeSettingsRepository()
    private val exporter = FakeQrExporter()
    private val logos = FakeLogoLoader()
    private var ids = 0
    private lateinit var vm: CreateViewModel

    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()); vm = newVm() }
    @After fun tearDown() = Dispatchers.resetMain()

    private fun newVm(s: FakeSettingsRepository = settings) =
        CreateViewModel(library, s, exporter, logos, Dispatchers.Unconfined, previewDebounceMs = 0, clock = { 5_000L }, newId = { "gen-${ids++}" })

    private fun ready() = vm.state.value.preview as PreviewState.Ready
    private fun fillUrl() { vm.selectType(PayloadType.URL); vm.setField(Fields.URL, "https://example.com/menu") }

    @Test fun startsIdle_andShowsNoErrorsBeforeTheUserTypes() {
        assertEquals(PreviewState.Idle, vm.state.value.preview); assertTrue(vm.state.value.fieldErrors.isEmpty()); assertFalse(vm.state.value.canExport)
    }

    @Test fun validUrl_rendersAVerifiedPreview() {
        fillUrl()
        val r = ready()
        assertEquals("https://example.com/menu", r.text); assertEquals(ReadabilityLevel.VERIFIED, r.report.level); assertTrue(vm.state.value.canExport)
        assertTrue(r.image.width > 0 && r.image.width == r.image.height)
    }

    @Test fun invalidInput_marksOnlyTouchedFields() {
        vm.selectType(PayloadType.WIFI)
        vm.setField(Fields.SSID, "Home")           // password still empty, but never touched
        assertTrue(vm.state.value.fieldErrors.isEmpty() || vm.state.value.fieldErrors.keys == setOf(Fields.SSID))
        vm.setField(Fields.PASSWORD, "short")
        assertEquals(setOf(Fields.PASSWORD), vm.state.value.fieldErrors.keys)
        assertTrue(vm.state.value.preview is PreviewState.Incomplete)
        vm.setField(Fields.PASSWORD, "longenough123")
        assertTrue(vm.state.value.fieldErrors.isEmpty()); assertEquals("WIFI:T:WPA;S:Home;P:longenough123;;", ready().text)
    }

    @Test fun everyTypeCanProduceAPreview() {
        val samples = mapOf(
            PayloadType.TEXT to mapOf(Fields.TEXT to "hello"), PayloadType.URL to mapOf(Fields.URL to "example.com"),
            PayloadType.WIFI to mapOf(Fields.SSID to "N", Fields.SECURITY to "NONE"), PayloadType.CONTACT to mapOf(Fields.FIRST to "Ada"),
            PayloadType.EMAIL to mapOf(Fields.TO to "a@b.com"), PayloadType.SMS to mapOf(Fields.NUMBER to "+15551234"),
            PayloadType.PHONE to mapOf(Fields.NUMBER to "+15551234"),
            PayloadType.CALENDAR to mapOf(Fields.EVENT_TITLE to "E", Fields.START to "2025-01-02 10:00", Fields.END to "2025-01-02 11:00"),
            PayloadType.GEO to mapOf(Fields.LAT to "1.5", Fields.LON to "2.5"), PayloadType.PRODUCT to mapOf(Fields.NAME to "Mug"),
            PayloadType.BUSINESS to mapOf(Fields.NAME to "Cafe"),
        )
        for (type in PayloadType.values()) {
            vm.selectType(type); samples.getValue(type).forEach { (k, v) -> vm.setField(k, v) }
            assertTrue("$type -> ${vm.state.value.preview}", vm.state.value.preview is PreviewState.Ready)
        }
    }

    @Test fun selectingAnotherTypeClearsTheForm() {
        fillUrl(); vm.selectType(PayloadType.TEXT)
        assertTrue(vm.state.value.fields.isEmpty()); assertEquals(PreviewState.Idle, vm.state.value.preview)
    }

    @Test fun tooMuchContent_isAnErrorState_notACrash() {
        vm.selectType(PayloadType.TEXT); vm.setField(Fields.TEXT, "x".repeat(2000)); vm.setStyle { it.copy(errorCorrection = ErrorCorrectionLevel.H) }
        assertTrue(vm.state.value.preview is PreviewState.Error); assertFalse(vm.state.value.canExport)
    }

    @Test fun failedReadability_blocksEveryExport() {
        fillUrl(); vm.setStyle { it.copy(foreground = 0xFFFFFFFF.toInt(), background = 0xFF000000.toInt()) }
        assertEquals(ReadabilityLevel.FAILED, ready().report.level); assertFalse(vm.state.value.canExport)
        vm.exportPng(512); vm.exportSvg(); vm.share()
        assertTrue(exporter.png.isEmpty() && exporter.svg.isEmpty() && exporter.shared.isEmpty())
        assertTrue(vm.state.value.message!!.contains("readability"))
    }

    @Test fun exportPng_svg_andShare_usingSanitisedNames() {
        vm.selectType(PayloadType.TEXT); vm.setField(Fields.TEXT, "../My: secret/file")
        vm.exportPng(1024)
        assertEquals(1, exporter.png.size); assertEquals("My_secret_file", exporter.png.single().second); assertTrue(exporter.png.single().first >= 1000)
        assertTrue(vm.state.value.message!!.startsWith("Saved to ")); assertFalse(vm.state.value.busy)
        vm.exportSvg(); assertEquals(1, exporter.svg.size); assertTrue(exporter.svg.single().startsWith("<?xml"))
        vm.share(); assertEquals(1, exporter.shared.size)
    }

    @Test fun exporterFailures_becomeMessages() {
        fillUrl(); exporter.error = java.io.IOException("disk")
        vm.exportPng(512)
        assertEquals("The file could not be saved.", vm.state.value.message); assertFalse(vm.state.value.busy)
    }

    @Test fun exportingBeforeTheFormIsComplete_isRefused() {
        vm.exportPng(512); assertTrue(vm.state.value.message!!.contains("Complete the form")); assertTrue(exporter.png.isEmpty())
    }

    @Test fun logo_raisesErrorCorrection_andSvgNotesLogoIsMissing() {
        fillUrl(); vm.setLogo("content://logo")
        val s = vm.state.value
        assertNotNull(s.style.logo); assertEquals(ErrorCorrectionLevel.H, s.style.errorCorrection)
        vm.exportSvg(); assertTrue(vm.state.value.message!!.contains("logo is not included"))
        vm.clearLogo(); assertNull(vm.state.value.style.logo)
    }

    @Test fun unusableLogoImage_isReported() {
        fillUrl(); logos.returnNull = true; vm.setLogo("content://bad")
        assertNull(vm.state.value.style.logo); assertTrue(vm.state.value.message!!.contains("could not be used"))
    }

    @Test fun logoSizeIsClamped() {
        fillUrl(); vm.setLogo("content://logo"); vm.setLogoFraction(0.9)
        assertEquals(CreateViewModel.MAX_LOGO_FRACTION, vm.state.value.style.logo!!.sizeFraction, 1e-9)
        vm.setLogoFraction(0.0); assertEquals(CreateViewModel.MIN_LOGO_FRACTION, vm.state.value.style.logo!!.sizeFraction, 1e-9)
    }

    @Test fun styleOptionsReachTheRenderer() {
        fillUrl(); val before = ready().image.argb
        vm.setStyle { it.copy(dots = DotStyle.DOTS, corners = CornerStyle.ROUNDED) }
        assertFalse(before.contentEquals(ready().image.argb)); assertEquals(DotStyle.DOTS, vm.state.value.style.dots)
    }

    @Test fun defaultErrorCorrectionComesFromSettings() {
        assertEquals(ErrorCorrectionLevel.H, newVm(FakeSettingsRepository(AppSettings(defaultErrorCorrection = ErrorCorrectionLevel.H))).state.value.style.errorCorrection)
    }

    @Test fun save_createsAGeneratedItem_thenUpdatesTheSameOneOnLaterSaves() {
        fillUrl(); vm.save()
        val first = library.items.value.single()
        assertEquals(ItemKind.GENERATED, first.kind); assertEquals(BarcodeFormat.QR_CODE, first.format); assertEquals(PayloadType.URL, first.payloadType)
        assertEquals("https://example.com/menu", first.content); assertTrue(first.styleSpec!!.contains("dots=SQUARE")); assertEquals(first.id, vm.state.value.savedItemId)
        vm.setField(Fields.URL, "https://example.com/other"); assertNull(vm.state.value.savedItemId)
        vm.save()
        val second = library.items.value.single()
        assertEquals(first.id, second.id); assertEquals("https://example.com/other", second.content); assertEquals(first.createdAt, second.createdAt)
    }

    @Test fun save_withoutAValidForm_isRefused() { vm.save(); assertTrue(library.items.value.isEmpty()); assertTrue(vm.state.value.message!!.contains("Complete")) }

    @Test fun save_failureIsReported() { fillUrl(); library.failUpserts = true; vm.save(); assertTrue(vm.state.value.message!!.contains("could not be saved")) }

    @Test fun loadGeneratedItem_prefillsFormAndStyle_andSavingUpdatesIt() {
        library.items.value = listOf(LibraryItem("g1", ItemKind.GENERATED, "WIFI:T:WPA;S:Cafe;P:coffee1234;H:true;;", BarcodeFormat.QR_CODE, PayloadType.WIFI, "My Cafe", 1, 1, true, "f1",
            "fg=FF0B3D91;bg=FFFFF4D6;dots=ROUNDED;corners=ROUNDED;ec=Q;quiet=4;logo=0.000"))
        vm.loadItem("g1")
        val s = vm.state.value
        assertEquals(PayloadType.WIFI, s.type); assertEquals("Cafe", s.fields[Fields.SSID]); assertEquals("true", s.fields[Fields.HIDDEN]); assertEquals("g1", s.editingItemId)
        assertEquals(DotStyle.ROUNDED, s.style.dots); assertEquals(ErrorCorrectionLevel.Q, s.style.errorCorrection); assertEquals(0xFF0B3D91.toInt(), s.style.foreground)
        assertTrue(s.preview is PreviewState.Ready)
        vm.setField(Fields.PASSWORD, "newpassword99"); vm.save()
        val saved = library.items.value.single()
        assertEquals("g1", saved.id); assertEquals("My Cafe", saved.title); assertTrue(saved.favorite); assertEquals("f1", saved.folderId); assertTrue(saved.content.contains("newpassword99"))
    }

    @Test fun loadScannedItem_actsAsATemplate_andSavingCreatesANewItem() {
        library.items.value = listOf(LibraryItem("s1", ItemKind.SCANNED, "https://example.com/x", BarcodeFormat.QR_CODE, PayloadType.URL, "x", 1, 1))
        vm.loadItem("s1")
        assertNull(vm.state.value.editingItemId); assertEquals("https://example.com/x", vm.state.value.fields[Fields.URL])
        vm.save()
        assertEquals(2, library.items.value.size); assertEquals(ItemKind.SCANNED, library.items.value.first { it.id == "s1" }.kind)
    }

    @Test fun savingAWifiCodeWithAPassword_marksTheItemSensitive_butAnOrdinaryUrlIsNot() {
        vm.selectType(PayloadType.WIFI); vm.setField(Fields.SSID, "Home"); vm.setField(Fields.PASSWORD, "longenough123"); vm.save()
        val wifi = library.items.value.single()
        assertTrue(wifi.sensitive); assertEquals("Wi-Fi: Home", wifi.title); assertFalse(wifi.title.contains("longenough123"))
        fillUrl(); vm.save()
        assertFalse(library.items.value.first { it.payloadType == PayloadType.URL }.sensitive)
    }

    @Test fun anOpenWifiNetwork_isNotSensitive() {
        vm.selectType(PayloadType.WIFI); vm.setField(Fields.SSID, "Cafe"); vm.setField(Fields.SECURITY, "NONE"); vm.save()
        assertFalse(library.items.value.single().sensitive)
    }

    @Test fun textThatContainsASecretLink_getsANeutralTitleAndIsMarkedSensitive() {
        vm.selectType(PayloadType.TEXT); vm.setField(Fields.TEXT, "otpauth://totp/Example:alice@example.com?secret=JBSWY3DPEHPK3PXP"); vm.save()
        val item = library.items.value.single()
        assertTrue(item.sensitive); assertEquals("One-time-password code", item.title); assertFalse(item.title.contains("JBSWY3DPEHPK3PXP"))
    }

    @Test fun anItemThatCannotBeDecrypted_isNotLoadedIntoTheForm() {
        library.items.value = listOf(LibraryItem("u1", ItemKind.GENERATED, "", BarcodeFormat.QR_CODE, PayloadType.WIFI, "Old", 1, 1, sensitive = true, unreadable = true))
        vm.loadItem("u1")
        assertTrue(vm.state.value.message!!.contains("not available on this device")); assertNull(vm.state.value.editingItemId); assertTrue(vm.state.value.fields.isEmpty())
    }

    @Test fun loadingAMalformedScan_fallsBackToPlainText() {
        library.items.value = listOf(LibraryItem("s2", ItemKind.SCANNED, "WIFI:T:WPA;P:x;;", BarcodeFormat.QR_CODE, PayloadType.WIFI, "bad", 1, 1))
        vm.loadItem("s2"); assertEquals(PayloadType.TEXT, vm.state.value.type); assertEquals("WIFI:T:WPA;P:x;;", vm.state.value.fields[Fields.TEXT])
    }

    @Test fun loadingAMissingItem_isReported_andNullIsIgnored() {
        vm.loadItem(null); assertNull(vm.state.value.message)
        vm.loadItem("nope"); assertTrue(vm.state.value.message!!.contains("no longer exists"))
    }
}
