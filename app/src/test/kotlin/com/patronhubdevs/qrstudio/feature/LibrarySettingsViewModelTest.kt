package com.patronhubdevs.qrstudio.feature

import com.patronhubdevs.qrstudio.domain.library.BackupFileKind
import com.patronhubdevs.qrstudio.domain.library.BackupOutcome
import com.patronhubdevs.qrstudio.domain.library.RestoreSummary
import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.library.RestoreMode
import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat
import com.patronhubdevs.qrstudio.domain.scan.ScanMode
import com.patronhubdevs.qrstudio.domain.settings.ThemeMode
import com.patronhubdevs.qrstudio.fakes.FakeBackupService
import com.patronhubdevs.qrstudio.fakes.FakeLibraryRepository
import com.patronhubdevs.qrstudio.fakes.FakeSettingsRepository
import com.patronhubdevs.qrstudio.feature.library.LibraryViewModel
import com.patronhubdevs.qrstudio.feature.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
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
class LibraryViewModelTest {
    private val repo = FakeLibraryRepository()
    private lateinit var vm: LibraryViewModel

    private fun item(id: String, kind: ItemKind = ItemKind.SCANNED, type: PayloadType = PayloadType.URL, title: String = "Item $id", created: Long = 1, fav: Boolean = false, content: String = "c-$id") =
        LibraryItem(id, kind, content, BarcodeFormat.QR_CODE, type, title, created, created, fav)

    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()); vm = LibraryViewModel(repo) }
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun emptyLibrary_isNotLoading_andNotFiltered() {
        val s = vm.state.value
        assertFalse(s.loading); assertTrue(s.items.isEmpty()); assertFalse(s.isFiltered); assertNull(s.loadError)
    }

    @Test fun listsNewestFirst_andReactsToChanges() {
        repo.items.value = listOf(item("a", created = 1), item("b", created = 9))
        assertEquals(listOf("b", "a"), vm.state.value.items.map { it.id })
        repo.items.value = repo.items.value + item("c", created = 5)
        assertEquals(listOf("b", "c", "a"), vm.state.value.items.map { it.id })
    }

    @Test fun filtersCombine_andClear() {
        repo.items.value = listOf(item("s", ItemKind.SCANNED), item("g", ItemKind.GENERATED, PayloadType.WIFI, fav = true), item("g2", ItemKind.GENERATED))
        vm.setKind(ItemKind.GENERATED); assertEquals(setOf("g", "g2"), vm.state.value.items.map { it.id }.toSet())
        vm.setFavoritesOnly(true); assertEquals(listOf("g"), vm.state.value.items.map { it.id })
        vm.setCategory(PayloadType.URL); assertTrue(vm.state.value.items.isEmpty()); assertTrue(vm.state.value.isFiltered)
        vm.clearFilters(); assertEquals(3, vm.state.value.items.size); assertFalse(vm.state.value.isFiltered)
    }

    @Test fun search_matchesTitleAndContent() {
        repo.items.value = listOf(item("a", title = "Cafe Wi-Fi"), item("b", content = "https://shop.example/promo"))
        vm.setQuery("cafe"); assertEquals(listOf("a"), vm.state.value.items.map { it.id })
        vm.setQuery("PROMO"); assertEquals(listOf("b"), vm.state.value.items.map { it.id })
        vm.setQuery("x".repeat(500)); assertEquals(200, vm.state.value.filter.query.length)
    }

    @Test fun favoriteToggle_rename_duplicate_delete() {
        repo.items.value = listOf(item("a"))
        vm.toggleFavorite(repo.items.value.single()); assertTrue(repo.items.value.single().favorite)
        vm.toggleFavorite(repo.items.value.single()); assertFalse(repo.items.value.single().favorite)
        vm.rename("a", "  New name "); assertEquals("New name", repo.items.value.single().title)
        vm.duplicate("a"); assertEquals(2, repo.items.value.size); assertTrue(repo.items.value.any { it.title == "Copy of New name" })
        vm.delete("a"); assertEquals(1, repo.items.value.size)
    }

    @Test fun invalidChanges_surfaceAsMessages() {
        repo.items.value = listOf(item("a"))
        vm.rename("a", "   "); assertEquals("A title cannot be empty.", vm.state.value.message)
        vm.consumeMessage(); assertNull(vm.state.value.message)
        vm.moveToFolder("a", "ghost"); assertTrue(vm.state.value.message!!.contains("no longer exists"))
    }

    @Test fun selection_followsTheItem_andClearsOnDelete() {
        repo.items.value = listOf(item("a", title = "Before"))
        vm.select("a"); assertEquals("Before", vm.state.value.selected!!.title)
        vm.rename("a", "After"); assertEquals("After", vm.state.value.selected!!.title)
        vm.delete("a"); assertNull(vm.state.value.selected)
    }

    @Test fun folders_createMoveFilterDelete() {
        repo.items.value = listOf(item("a"), item("b"))
        vm.createFolder("Work"); val folder = vm.state.value.folders.single()
        vm.moveToFolder("a", folder.id); vm.setFolder(folder.id)
        assertEquals(listOf("a"), vm.state.value.items.map { it.id })
        vm.deleteFolder(folder.id)
        assertNull(vm.state.value.filter.folderId); assertEquals(2, vm.state.value.items.size); assertNull(repo.items.value.first { it.id == "a" }.folderId)
        vm.createFolder("  "); assertTrue(vm.state.value.message!!.contains("cannot be empty"))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val settings = FakeSettingsRepository()
    private val library = FakeLibraryRepository()
    private val backup = FakeBackupService()
    private lateinit var vm: SettingsViewModel

    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()); vm = SettingsViewModel(settings, library, backup) }
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun defaultsAreOfflineAndPrivate() {
        val s = vm.state.value.settings
        assertEquals(ThemeMode.SYSTEM, s.theme); assertTrue(s.autoSaveScans)
    }

    @Test fun settersPersist() {
        vm.setTheme(ThemeMode.DARK); vm.setDynamicColor(false); vm.setAutoSaveScans(false); vm.setVibrate(false)
        vm.setDefaultScanMode(ScanMode.CONTINUOUS); vm.setDefaultErrorCorrection(ErrorCorrectionLevel.Q)
        val s = vm.state.value.settings
        assertEquals(ThemeMode.DARK, s.theme); assertFalse(s.dynamicColor); assertFalse(s.autoSaveScans); assertFalse(s.vibrateOnScan)
        assertEquals(ScanMode.CONTINUOUS, s.defaultScanMode); assertEquals(ErrorCorrectionLevel.Q, s.defaultErrorCorrection)
        assertEquals(s, settings.current)
    }

    @Test fun encryptedExport_sendsThePasswordOnce_andTellsTheUserToKeepIt() {
        backup.exportResult = BackupOutcome.Exported(3, encrypted = true)
        vm.prepareExport("a decent password".toCharArray()); vm.exportBackup("content://dest")
        assertEquals(listOf("content://dest" to "a decent password"), backup.exports)
        assertTrue(vm.state.value.message!!.startsWith("Encrypted backup saved (3 items)")); assertTrue(vm.state.value.message!!.contains("cannot be recovered")); assertFalse(vm.state.value.busy)
        vm.exportBackup("content://again"); assertEquals("the password must not be reused for a later export", null, backup.exports.last().second)
    }

    @Test fun unencryptedExport_isLabelledAsNotProtected_andReportsLeftOutSensitiveItems() {
        backup.exportResult = BackupOutcome.Exported(2, encrypted = false, excludedSensitive = 4)
        vm.prepareExport(null); vm.exportBackup("content://dest")
        assertEquals(listOf("content://dest" to null), backup.exports)
        val m = vm.state.value.message!!
        assertTrue(m.startsWith("UNENCRYPTED")); assertTrue(m.contains("not protected")); assertTrue(m.contains("4 sensitive items were left out"))
        assertFalse("must never call a plain file secure", m.contains("secure", ignoreCase = true) || m.contains("safe", ignoreCase = true))
    }

    @Test fun exportPasswords_areZeroedWhenReplacedOrCancelled() {
        val first = "first password here".toCharArray(); vm.prepareExport(first)
        val second = "second password here".toCharArray(); vm.prepareExport(second)
        assertTrue("replaced password must be wiped", first.all { it == '\u0000' })
        vm.cancelExport(); assertTrue("cancelled password must be wiped", second.all { it == '\u0000' })
        vm.exportBackup("content://dest"); assertEquals(null, backup.exports.single().second)
    }

    @Test fun exportFailure_isShownVerbatim() {
        backup.exportResult = BackupOutcome.Failed("Use at least 10 characters.")
        vm.prepareExport("short".toCharArray()); vm.exportBackup("content://dest"); assertEquals("Use at least 10 characters.", vm.state.value.message)
    }

    @Test fun restore_requiresAChosenFile_thenModeChoice() {
        vm.restore(RestoreMode.MERGE); assertTrue(backup.restores.isEmpty())
        vm.chooseRestoreFile("content://src"); assertEquals("content://src", vm.state.value.pendingRestore); assertFalse(vm.state.value.pendingRestoreEncrypted)
        vm.cancelRestore(); assertNull(vm.state.value.pendingRestore)
        vm.chooseRestoreFile("content://src"); vm.restore(RestoreMode.REPLACE)
        assertEquals(listOf(Triple("content://src", RestoreMode.REPLACE, null as String?)), backup.restores); assertNull(vm.state.value.pendingRestore)
        assertTrue(vm.state.value.message!!.contains("Restored 2 items")); assertTrue(vm.state.value.message!!.contains("skipped 1"))
    }

    @Test fun encryptedBackups_askForAPassword_andWrongPasswordsKeepTheFileSelected() {
        backup.inspectResult = BackupFileKind.ENCRYPTED
        vm.chooseRestoreFile("content://enc"); assertTrue(vm.state.value.pendingRestoreEncrypted)
        backup.restoreResult = BackupOutcome.WrongPassphrase
        vm.restore(RestoreMode.MERGE, "wrong password!!".toCharArray())
        assertEquals("content://enc", vm.state.value.pendingRestore); assertTrue(vm.state.value.pendingRestoreEncrypted)
        assertTrue(vm.state.value.message!!.contains("Wrong password, or the file was modified")); assertTrue(vm.state.value.message!!.contains("Nothing was changed"))
        backup.restoreResult = BackupOutcome.Restored(RestoreSummary(5, 0, 0))
        vm.restore(RestoreMode.MERGE, "right password!!!".toCharArray())
        assertEquals(listOf("wrong password!!", "right password!!!"), backup.restores.map { it.third }); assertNull(vm.state.value.pendingRestore)
        assertTrue(vm.state.value.message!!.contains("Restored 5 items"))
    }

    @Test fun missingPasswordIsRequested_notTreatedAsSuccess() {
        backup.inspectResult = BackupFileKind.ENCRYPTED; vm.chooseRestoreFile("content://enc")
        backup.restoreResult = BackupOutcome.PassphraseRequired; vm.restore(RestoreMode.MERGE)
        assertTrue(vm.state.value.message!!.contains("password-protected")); assertEquals("content://enc", vm.state.value.pendingRestore)
    }

    @Test fun unreadableFiles_areRefusedBeforeAnyRestoreIsAttempted() {
        backup.inspectResult = BackupFileKind.UNREADABLE; vm.chooseRestoreFile("content://junk")
        assertNull(vm.state.value.pendingRestore); assertTrue(vm.state.value.message!!.contains("not a QR Studio backup")); assertTrue(backup.restores.isEmpty())
    }

    @Test fun restoreRejection_isShown_andClearsTheSelection() {
        backup.restoreResult = BackupOutcome.Failed("This is not a valid QR Studio backup.")
        vm.chooseRestoreFile("content://src"); vm.restore(RestoreMode.MERGE)
        assertEquals("This is not a valid QR Studio backup.", vm.state.value.message); assertNull(vm.state.value.pendingRestore)
    }

    @Test fun clearScanHistory_canKeepFavorites_andLeavesCreatedCodes() {
        fun i(id: String, kind: ItemKind, fav: Boolean) = LibraryItem(id, kind, "c", BarcodeFormat.QR_CODE, PayloadType.TEXT, id, 1, 1, fav)
        library.items.value = listOf(i("s1", ItemKind.SCANNED, false), i("s2", ItemKind.SCANNED, true), i("g1", ItemKind.GENERATED, false))
        vm.clearScanHistory(keepFavorites = true); assertEquals(setOf("s2", "g1"), library.items.value.map { it.id }.toSet())
        vm.clearScanHistory(keepFavorites = false); assertEquals(listOf("g1"), library.items.value.map { it.id })
        assertTrue(vm.state.value.message!!.contains("cleared"))
    }
}
