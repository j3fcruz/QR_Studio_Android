package com.patronhubdevs.qrstudio.data

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.patronhubdevs.qrstudio.data.backup.BackupManager
import com.patronhubdevs.qrstudio.data.db.AppDatabase
import com.patronhubdevs.qrstudio.data.repo.RoomLibraryRepository
import com.patronhubdevs.qrstudio.domain.crypto.AesGcmContentProtector
import com.patronhubdevs.qrstudio.domain.crypto.ContentTokens
import com.patronhubdevs.qrstudio.domain.crypto.SecretKeyProvider
import com.patronhubdevs.qrstudio.domain.crypto.UnavailableContentProtector
import com.patronhubdevs.qrstudio.domain.library.BackupFileKind
import com.patronhubdevs.qrstudio.domain.library.BackupOutcome
import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryFilter
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.library.RestoreMode
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/** Export -> restore through a real ContentResolver with file:// URIs and an in-memory Room database. */
@RunWith(AndroidJUnit4::class)
class BackupManagerTest {
    private lateinit var ctx: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: RoomLibraryRepository
    private lateinit var manager: BackupManager
    private lateinit var file: File
    private val password get() = "a decent backup password".toCharArray()
    private val secret = "WIFI:T:WPA;S:Home;P:SuperSecretPassw0rd;;"

    private val key = object : SecretKeyProvider { override fun key(): SecretKey = SecretKeySpec(ByteArray(32) { (it * 3).toByte() }, "AES") }
    private fun uri() = Uri.fromFile(file).toString()
    private fun item(id: String, content: String = "https://example.com/$id", sensitive: Boolean = false) =
        LibraryItem(id, ItemKind.GENERATED, content, BarcodeFormat.QR_CODE, PayloadType.URL, "Item $id", 1, 1, true, sensitive = sensitive)
    private fun ids() = runBlocking { repo.observeItems(LibraryFilter()).first().map { it.id }.toSet() }

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = RoomLibraryRepository(db, protector = AesGcmContentProtector(key))
        manager = BackupManager(ctx.contentResolver, repo)
        file = File(ctx.cacheDir, "backup-test-${System.nanoTime()}.bin")
    }

    @After fun tearDown() { db.close(); file.delete() }

    @Test fun encryptedExport_roundTripsEverything_includingSensitive_andTheFileHoldsNoPlaintext() = runBlocking {
        val folder = repo.createFolder("Home"); repo.upsert(item("a").copy(folderId = folder.id)); repo.upsert(item("s", secret, sensitive = true))
        assertEquals(BackupOutcome.Exported(2, encrypted = true, excludedSensitive = 0), manager.export(uri(), password))
        val bytes = file.readBytes(); val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("QSB1")); for (needle in listOf("SuperSecretPassw0rd", "WIFI", "example.com", "Home", "patronhubdevs")) assertFalse("file leaks '$needle'", text.contains(needle))
        assertEquals(BackupFileKind.ENCRYPTED, manager.inspect(uri()))
        repo.delete("a"); repo.delete("s"); repo.deleteFolder(folder.id)
        val restored = manager.restore(uri(), RestoreMode.MERGE, password) as BackupOutcome.Restored
        assertEquals(2, restored.summary.itemsAdded); assertEquals(setOf("a", "s"), ids())
        assertEquals(secret, repo.getItem("s")!!.content); assertTrue(db.libraryDao().getItem("s")!!.content.startsWith(ContentTokens.PREFIX))
    }

    @Test fun unencryptedExport_leavesSensitiveItemsOut_andReportsHowMany() = runBlocking {
        repo.upsert(item("a")); repo.upsert(item("s", secret, sensitive = true))
        assertEquals(BackupOutcome.Exported(1, encrypted = false, excludedSensitive = 1), manager.export(uri(), null))
        val text = file.readText(); assertFalse(text.contains("SuperSecretPassw0rd")); assertTrue(text.contains("example.com/a")); assertEquals(BackupFileKind.PLAIN, manager.inspect(uri()))
    }

    @Test fun wrongPassword_changesNothing() = runBlocking {
        repo.upsert(item("a")); manager.export(uri(), password); repo.delete("a"); repo.upsert(item("keep"))
        assertEquals(BackupOutcome.WrongPassphrase, manager.restore(uri(), RestoreMode.REPLACE, "not the password!!".toCharArray()))
        assertEquals(setOf("keep"), ids())
    }

    @Test fun aTamperedBackup_isRejectedBeforeAnythingChanges() = runBlocking {
        repo.upsert(item("a")); manager.export(uri(), password); repo.upsert(item("keep"))
        val bytes = file.readBytes()
        for (pos in listOf(10, 30, 45, bytes.size / 2, bytes.size - 1)) {
            file.writeBytes(bytes.copyOf().also { it[pos] = (it[pos].toInt() xor 0x01).toByte() })
            val r = manager.restore(uri(), RestoreMode.REPLACE, password)
            assertTrue("byte $pos: $r", r == BackupOutcome.WrongPassphrase)
            assertEquals(setOf("a", "keep"), ids())
        }
    }

    @Test fun anEncryptedFileWithoutAPassword_asksForOne() = runBlocking {
        repo.upsert(item("a")); manager.export(uri(), password)
        assertEquals(BackupOutcome.PassphraseRequired, manager.restore(uri(), RestoreMode.MERGE, null))
    }

    @Test fun malformedFiles_failCleanly_andChangeNothing() = runBlocking {
        repo.upsert(item("keep"))
        for (content in listOf("this is not a backup", "", "{", "{\"format\":\"other\"}", "QSB1")) {
            file.writeText(content)
            assertTrue("'$content'", manager.restore(uri(), RestoreMode.REPLACE, password) is BackupOutcome.Failed)
        }
        assertTrue(manager.restore(Uri.fromFile(File(file.parentFile, "missing.json")).toString(), RestoreMode.REPLACE, null) is BackupOutcome.Failed)
        file.writeText("garbage"); assertEquals(BackupFileKind.UNREADABLE, manager.inspect(uri()))
        assertEquals(setOf("keep"), ids())
    }

    @Test fun aPlainBackupThatHidesASecret_isEncryptedWhenRestored() = runBlocking {
        file.writeText("""{"format":"patronhubdevs-qrstudio-backup","version":1,"exportedAt":1,"items":[{"id":"x","kind":"SCANNED","content":"$secret","createdAt":1,"updatedAt":1,"sensitive":false}]}""")
        assertTrue(manager.restore(uri(), RestoreMode.MERGE, null) is BackupOutcome.Restored)
        assertTrue(db.libraryDao().getItem("x")!!.content.startsWith(ContentTokens.PREFIX)); assertEquals(secret, repo.getItem("x")!!.content)
    }

    @Test fun weakExportPasswords_areRefused_andNoFileIsWritten() = runBlocking {
        repo.upsert(item("a"))
        assertTrue(manager.export(uri(), "short".toCharArray()) is BackupOutcome.Failed); assertFalse(file.exists() && file.length() > 0)
    }

    @Test fun exportPasswordArraysAreWipedAfterUse() = runBlocking {
        val pw = password; repo.upsert(item("a")); manager.export(uri(), pw)
        assertTrue(pw.all { it == '\u0000' })
    }

    @Test fun restoringSensitiveItemsOnADeviceWithoutEncryption_fails_andStoresNothing() = runBlocking {
        repo.upsert(item("s", secret, sensitive = true)); manager.export(uri(), password)
        val weak = RoomLibraryRepository(db, protector = UnavailableContentProtector); db.libraryDao().deleteAllItems()
        val r = BackupManager(ctx.contentResolver, weak).restore(uri(), RestoreMode.MERGE, password)
        assertTrue(r.toString(), r is BackupOutcome.Failed); assertTrue(db.libraryDao().allItemIds().isEmpty())
    }
}
