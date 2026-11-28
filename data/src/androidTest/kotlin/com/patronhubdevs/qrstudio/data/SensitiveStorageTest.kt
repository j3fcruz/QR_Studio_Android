package com.patronhubdevs.qrstudio.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.patronhubdevs.qrstudio.data.db.AppDatabase
import com.patronhubdevs.qrstudio.data.repo.RoomLibraryRepository
import com.patronhubdevs.qrstudio.domain.crypto.AesGcmContentProtector
import com.patronhubdevs.qrstudio.domain.crypto.ContentProtector
import com.patronhubdevs.qrstudio.domain.crypto.ContentTokens
import com.patronhubdevs.qrstudio.domain.crypto.SecretKeyProvider
import com.patronhubdevs.qrstudio.domain.crypto.UnavailableContentProtector
import com.patronhubdevs.qrstudio.domain.library.BackupSnapshot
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/** Encryption at rest through Room, with a fixed in-memory key (the Keystore itself is covered by AndroidKeystoreKeyProviderTest). */
@RunWith(AndroidJUnit4::class)
class SensitiveStorageTest {
    private lateinit var db: AppDatabase
    private val otp = "otpauth://totp/Example:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=Example"

    private fun keyOf(seed: Int) = object : SecretKeyProvider { override fun key(): SecretKey = SecretKeySpec(ByteArray(32) { (it + seed).toByte() }, "AES") }
    private fun repo(protector: ContentProtector = AesGcmContentProtector(keyOf(1))) = RoomLibraryRepository(db, protector = protector)
    private fun item(id: String, content: String, sensitive: Boolean = false, title: String = "T $id") =
        LibraryItem(id, ItemKind.SCANNED, content, BarcodeFormat.QR_CODE, PayloadType.URL, title, 1, 1, sensitive = sensitive)
    private fun raw(id: String) = runBlocking { db.libraryDao().getItem(id)!!.content }

    @Before fun setUp() { db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).allowMainThreadQueries().build() }
    @After fun tearDown() = db.close()

    @Test fun sensitiveItem_isStoredAsCiphertext_andReadBackAsPlaintext() = runBlocking {
        repo().upsert(item("a", otp, sensitive = true))
        val stored = raw("a")
        assertTrue(stored.startsWith(ContentTokens.PREFIX))
        for (needle in listOf("JBSWY3DPEHPK3PXP", "alice", "otpauth")) assertFalse("ciphertext leaks '$needle'", stored.contains(needle))
        val back = repo().getItem("a")!!
        assertEquals(otp, back.content); assertTrue(back.sensitive); assertFalse(back.unreadable)
    }

    @Test fun ordinaryItems_stayReadableInTheDatabase() = runBlocking {
        repo().upsert(item("a", "https://example.com/menu")); assertEquals("https://example.com/menu", raw("a")); assertFalse(repo().getItem("a")!!.sensitive)
    }

    @Test fun secretContent_isEncrypted_evenWhenTheCallerForgetsTheFlag() = runBlocking {
        repo().upsert(item("a", otp, sensitive = false)); assertTrue(raw("a").startsWith(ContentTokens.PREFIX)); assertEquals(otp, repo().getItem("a")!!.content)
    }

    @Test fun contentThatImitatesTheStorageMarker_isWrapped_notMisread() = runBlocking {
        repo().upsert(item("a", "enc1:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")); assertEquals("enc1:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", repo().getItem("a")!!.content)
    }

    @Test fun anotherKey_meansUnreadable_neverGarbage() = runBlocking {
        repo().upsert(item("a", otp, sensitive = true))
        val other = repo(AesGcmContentProtector(keyOf(2))).getItem("a")!!
        assertTrue(other.unreadable); assertTrue(other.sensitive); assertEquals("", other.content)
    }

    @Test fun tamperedCiphertext_isDetected() = runBlocking {
        repo().upsert(item("a", otp, sensitive = true))
        val e = db.libraryDao().getItem("a")!!
        val flipped = e.content.dropLast(6) + (if (e.content.takeLast(6) == "AAAAAA") "BBBBBB" else "AAAAAA")
        db.libraryDao().upsertItem(e.copy(content = flipped))
        assertTrue(repo().getItem("a")!!.unreadable)
    }

    @Test fun ciphertextMovedToAnotherRow_isRejected() = runBlocking {
        repo().upsert(item("a", otp, sensitive = true)); repo().upsert(item("b", "otpauth://totp/Other?secret=ZZZZZZZZZZZZZZZZ", sensitive = true))
        val a = db.libraryDao().getItem("a")!!; val b = db.libraryDao().getItem("b")!!
        db.libraryDao().upsertItem(a.copy(content = b.content)); db.libraryDao().upsertItem(b.copy(content = a.content))
        assertTrue(repo().getItem("a")!!.unreadable); assertTrue(repo().getItem("b")!!.unreadable)
    }

    @Test fun backupsNeverContainUnreadableItems() = runBlocking {
        repo().upsert(item("ok", "https://example.com")); repo().upsert(item("s", otp, sensitive = true))
        assertEquals(setOf("ok"), repo(AesGcmContentProtector(keyOf(2))).snapshot().items.map { it.id }.toSet())
        assertEquals(setOf("ok", "s"), repo().snapshot().items.map { it.id }.toSet())
    }

    @Test fun duplicates_getTheirOwnCiphertext_andUnreadableItemsAreNotCopied() = runBlocking {
        val r = repo(); r.upsert(item("a", otp, sensitive = true))
        val copy = r.duplicate("a")!!
        assertEquals(otp, r.getItem(copy.id)!!.content); assertNotEquals(raw("a"), raw(copy.id))
        assertNull(repo(AesGcmContentProtector(keyOf(2))).duplicate("a"))
    }

    @Test fun withoutEncryption_sensitiveItemsAreRefused_andNothingIsStored() = runBlocking {
        val r = repo(UnavailableContentProtector)
        assertThrows(IllegalStateException::class.java) { runBlocking { r.upsert(item("a", otp, sensitive = true)) } }
        assertNull(db.libraryDao().getItem("a")); r.upsert(item("ok", "https://example.com")); assertNotNull(db.libraryDao().getItem("ok"))
    }

    @Test fun restoringSensitiveItemsWithoutEncryption_rollsBackEverything() = runBlocking {
        val r = repo(UnavailableContentProtector)
        assertThrows(IllegalStateException::class.java) { runBlocking { r.restore(BackupSnapshot(emptyList(), listOf(item("ok", "https://example.com"), item("s", otp, sensitive = true))), RestoreMode.MERGE) } }
        assertTrue("the transaction must roll back, including the ordinary item", db.libraryDao().allItemIds().isEmpty())
    }

    @Test fun legacyPlaintextRows_areEncryptedExactlyOnce() = runBlocking {
        val plain = LibraryItem("old", ItemKind.SCANNED, otp, BarcodeFormat.QR_CODE, PayloadType.URL, "x", 1, 1)
        val r = repo()
        db.libraryDao().upsertItem(com.patronhubdevs.qrstudio.data.db.LibraryItemEntity("old", "SCANNED", otp, "QR_CODE", "URL", "x", 1, 1, false, null, null))
        db.libraryDao().upsertItem(com.patronhubdevs.qrstudio.data.db.LibraryItemEntity("fine", "SCANNED", "https://example.com", "QR_CODE", "URL", "y", 1, 1, false, null, null))
        assertEquals(otp, raw("old"))
        assertEquals(1, r.encryptLegacySensitive())
        assertTrue(raw("old").startsWith(ContentTokens.PREFIX)); assertEquals("https://example.com", raw("fine")); assertEquals(otp, r.getItem("old")!!.content)
        assertEquals(0, r.encryptLegacySensitive()); assertNotNull(plain)
    }

    @Test fun searchCannotSeeEncryptedContent_onlyTheTitle() = runBlocking {
        val r = repo(); r.upsert(item("a", "otpauth://totp/x?secret=NEEDLEVALUE123", sensitive = true, title = "One-time-password code"))
        assertTrue(r.observeItems(LibraryFilter(query = "NEEDLEVALUE")).first().isEmpty())
        assertEquals(listOf("a"), r.observeItems(LibraryFilter(query = "one-time")).first().map { it.id })
    }
}
