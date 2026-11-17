package com.patronhubdevs.qrstudio.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.patronhubdevs.qrstudio.data.db.AppDatabase
import com.patronhubdevs.qrstudio.data.repo.RoomLibraryRepository
import com.patronhubdevs.qrstudio.domain.library.BackupSnapshot
import com.patronhubdevs.qrstudio.domain.library.Folder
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

@RunWith(AndroidJUnit4::class)
class LibraryRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: RoomLibraryRepository
    private var now = 1_000L
    private var counter = 0

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = RoomLibraryRepository(db, clock = { now++ }, newId = { "id-${counter++}" })
    }

    @After fun tearDown() = db.close()

    private fun item(id: String, kind: ItemKind = ItemKind.SCANNED, content: String = "https://example.com/$id", type: PayloadType = PayloadType.URL,
                     title: String = "Item $id", created: Long = 1L, fav: Boolean = false, folder: String? = null) =
        LibraryItem(id, kind, content, BarcodeFormat.QR_CODE, type, title, created, created, fav, folder)

    private fun ids(filter: LibraryFilter = LibraryFilter()) = runBlocking { repo.observeItems(filter).first().map { it.id } }

    @Test fun upsert_get_delete() = runBlocking {
        repo.upsert(item("a")); assertEquals("Item a", repo.getItem("a")?.title)
        repo.upsert(item("a", title = "Changed")); assertEquals(listOf("a"), ids()); assertEquals("Changed", repo.getItem("a")?.title)
        repo.delete("a"); assertNull(repo.getItem("a")); assertTrue(ids().isEmpty())
    }

    @Test fun newestFirst() = runBlocking {
        repo.upsert(item("old", created = 1)); repo.upsert(item("new", created = 9)); repo.upsert(item("mid", created = 5))
        assertEquals(listOf("new", "mid", "old"), ids())
    }

    @Test fun filters_kind_favorites_category_folder() = runBlocking {
        val folder = repo.createFolder("Work")
        repo.upsert(item("s1", ItemKind.SCANNED)); repo.upsert(item("g1", ItemKind.GENERATED, type = PayloadType.WIFI, fav = true))
        repo.upsert(item("g2", ItemKind.GENERATED, folder = folder.id, created = 2))
        assertEquals(setOf("g1", "g2"), ids(LibraryFilter(kind = ItemKind.GENERATED)).toSet())
        assertEquals(listOf("g1"), ids(LibraryFilter(favoritesOnly = true)))
        assertEquals(listOf("g1"), ids(LibraryFilter(category = PayloadType.WIFI)))
        assertEquals(listOf("g2"), ids(LibraryFilter(folderId = folder.id)))
        assertEquals(listOf("g1"), ids(LibraryFilter(kind = ItemKind.GENERATED, favoritesOnly = true)))
    }

    @Test fun search_matchesTitleAndContent_caseInsensitive_andTreatsWildcardsLiterally() = runBlocking {
        repo.upsert(item("a", title = "Wi-Fi Cafe", content = "WIFI:S:Cafe;;")); repo.upsert(item("b", title = "Discount", content = "50% off"))
        repo.upsert(item("c", title = "under_score", content = "x")); repo.upsert(item("d", title = "underXscore", content = "y"))
        assertEquals(listOf("a"), ids(LibraryFilter(query = "cafe")))
        assertEquals(listOf("b"), ids(LibraryFilter(query = "50%")))
        assertEquals("a literal underscore must not match any character", listOf("c"), ids(LibraryFilter(query = "r_s")))
        assertEquals(4, ids(LibraryFilter(query = "  ")).size)
        assertTrue(ids(LibraryFilter(query = "nothing-like-this")).isEmpty())
    }

    @Test fun favoriteRenameDuplicate() = runBlocking {
        repo.upsert(item("a", fav = true, folder = null))
        repo.setFavorite("a", false); assertFalse(repo.getItem("a")!!.favorite)
        repo.rename("a", "  Better  "); assertEquals("Better", repo.getItem("a")!!.title)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.rename("a", "   ") } }
        repo.setFavorite("a", true)
        val copy = repo.duplicate("a")!!
        assertNotEquals("a", copy.id); assertEquals("Copy of Better", copy.title); assertFalse(copy.favorite); assertEquals(repo.getItem("a")!!.content, copy.content)
        assertEquals("Copy of Better", repo.duplicate(copy.id)!!.title)
        assertNull(repo.duplicate("missing"))
    }

    @Test fun deletingFolder_unfilesItsItems_insteadOfDeletingThem() = runBlocking {
        val f = repo.createFolder("Temp"); repo.upsert(item("a", folder = f.id))
        repo.deleteFolder(f.id)
        assertNotNull(repo.getItem("a")); assertNull(repo.getItem("a")!!.folderId); assertTrue(repo.observeFolders().first().isEmpty())
    }

    @Test fun folders_validateNamesAndMoves() = runBlocking {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.createFolder("  ") } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.createFolder("x".repeat(61)) } }
        val f = repo.createFolder(" Trips "); assertEquals("Trips", f.name)
        repo.renameFolder(f.id, "Travel"); assertEquals("Travel", repo.observeFolders().first().single().name)
        repo.upsert(item("a")); repo.moveToFolder("a", f.id); assertEquals(f.id, repo.getItem("a")!!.folderId)
        repo.moveToFolder("a", null); assertNull(repo.getItem("a")!!.folderId)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.moveToFolder("a", "nope") } }
    }

    @Test fun clearHistory_keepsFavoritesWhenAsked_andNeverTouchesOtherKinds() = runBlocking {
        repo.upsert(item("s1")); repo.upsert(item("s2", fav = true)); repo.upsert(item("g1", ItemKind.GENERATED))
        repo.clear(ItemKind.SCANNED, keepFavorites = true); assertEquals(setOf("s2", "g1"), ids().toSet())
        repo.clear(ItemKind.SCANNED, keepFavorites = false); assertEquals(listOf("g1"), ids())
    }

    @Test fun snapshotAndRestore_merge_skipsExistingIdsAndFixesDanglingFolders() = runBlocking {
        val f = repo.createFolder("Keep"); repo.upsert(item("a", content = "mine", folder = f.id))
        val snap = BackupSnapshot(listOf(Folder(f.id, "Other name", 1), Folder("f2", "New", 1)),
            listOf(item("a", content = "theirs"), item("b", folder = "f2"), item("c", folder = "ghost")))
        val summary = repo.restore(snap, RestoreMode.MERGE)
        assertEquals(2, summary.itemsAdded); assertEquals(1, summary.itemsSkipped); assertEquals(1, summary.foldersAdded)
        assertEquals("existing data is never overwritten by a merge", "mine", repo.getItem("a")!!.content)
        assertEquals("f2", repo.getItem("b")!!.folderId); assertNull(repo.getItem("c")!!.folderId)
        assertEquals("Keep", repo.observeFolders().first().first { it.id == f.id }.name)
    }

    @Test fun restore_replace_swapsEverything_andRoundTripsASnapshot() = runBlocking {
        repo.upsert(item("old")); repo.createFolder("Old")
        val incoming = BackupSnapshot(listOf(Folder("f1", "Imported", 1)), listOf(item("n1", folder = "f1"), item("n2")))
        repo.restore(incoming, RestoreMode.REPLACE)
        assertEquals(setOf("n1", "n2"), ids().toSet()); assertEquals(listOf("Imported"), repo.observeFolders().first().map { it.name })
        val snap = repo.snapshot()
        assertEquals(setOf("n1", "n2"), snap.items.map { it.id }.toSet())
        repo.restore(snap, RestoreMode.REPLACE); assertEquals(setOf("n1", "n2"), ids().toSet())
    }
}
