package com.patronhubdevs.qrstudio.data

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.patronhubdevs.qrstudio.data.backup.BackupManager
import com.patronhubdevs.qrstudio.data.db.AppDatabase
import com.patronhubdevs.qrstudio.data.repo.RoomLibraryRepository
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Export -> restore round trip through a real ContentResolver using file:// URIs, against an in-memory Room database. */
@RunWith(AndroidJUnit4::class)
class BackupManagerTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: RoomLibraryRepository
    private lateinit var manager: BackupManager
    private lateinit var file: File

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = RoomLibraryRepository(db)
        manager = BackupManager(ctx.contentResolver, repo)
        file = File(ctx.cacheDir, "backup-test-${System.nanoTime()}.json")
    }

    @After fun tearDown() { db.close(); file.delete() }

    private fun item(id: String) = LibraryItem(id, ItemKind.GENERATED, "WIFI:T:WPA;S:N;P:12345678;;", BarcodeFormat.QR_CODE, PayloadType.WIFI, "Net $id", 1, 1, true)

    @Test fun exportThenRestore_roundTrips() = runBlocking {
        val folder = repo.createFolder("Home"); repo.upsert(item("a").copy(folderId = folder.id)); repo.upsert(item("b"))
        assertEquals(BackupOutcome.Exported(2), manager.export(Uri.fromFile(file).toString()))
        assertTrue(file.length() > 0)
        repo.delete("a"); repo.delete("b"); repo.deleteFolder(folder.id)
        val restored = manager.restore(Uri.fromFile(file).toString(), RestoreMode.MERGE) as BackupOutcome.Restored
        assertEquals(2, restored.summary.itemsAdded); assertEquals(1, restored.summary.foldersAdded)
        assertEquals(setOf("a", "b"), repo.observeItems(LibraryFilter()).first().map { it.id }.toSet())
        assertEquals(folder.id, repo.getItem("a")!!.folderId)
    }

    @Test fun restoringGarbageOrMissingFiles_failsCleanly_andChangesNothing() = runBlocking {
        repo.upsert(item("keep"))
        file.writeText("this is not a backup")
        assertTrue(manager.restore(Uri.fromFile(file).toString(), RestoreMode.REPLACE) is BackupOutcome.Failed)
        assertTrue(manager.restore(Uri.fromFile(File(file.parentFile, "does-not-exist.json")).toString(), RestoreMode.REPLACE) is BackupOutcome.Failed)
        assertEquals(listOf("keep"), repo.observeItems(LibraryFilter()).first().map { it.id })
    }
}
