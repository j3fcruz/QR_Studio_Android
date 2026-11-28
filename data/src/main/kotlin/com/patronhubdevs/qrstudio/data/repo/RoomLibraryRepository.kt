package com.patronhubdevs.qrstudio.data.repo

import androidx.room.withTransaction
import com.patronhubdevs.qrstudio.data.db.AppDatabase
import com.patronhubdevs.qrstudio.data.db.toDomain
import com.patronhubdevs.qrstudio.data.db.toEntity
import com.patronhubdevs.qrstudio.domain.crypto.ContentProtector
import com.patronhubdevs.qrstudio.domain.crypto.ContentTokens
import com.patronhubdevs.qrstudio.domain.crypto.UnavailableContentProtector
import com.patronhubdevs.qrstudio.domain.library.BackupSnapshot
import com.patronhubdevs.qrstudio.domain.library.Folder
import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryFilter
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.library.LibraryRepository
import com.patronhubdevs.qrstudio.domain.library.RestoreMode
import com.patronhubdevs.qrstudio.domain.library.RestoreSummary
import com.patronhubdevs.qrstudio.domain.privacy.SensitivityClassifier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class RoomLibraryRepository(
    private val db: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    /** Encrypts sensitive items. The default refuses to store them at all (fail closed), so forgetting to wire a key can never cause plaintext storage. */
    private val protector: ContentProtector = UnavailableContentProtector,
) : LibraryRepository {
    private val dao get() = db.libraryDao()

    override fun observeItems(filter: LibraryFilter): Flow<List<LibraryItem>> =
        dao.observeItems(
            kind = filter.kind?.name,
            favoritesOnly = filter.favoritesOnly,
            folderId = filter.folderId,
            category = filter.category?.name,
            pattern = likePattern(filter.query),
        ).map { list -> list.map { it.toDomain(protector) } }

    override fun observeFolders(): Flow<List<Folder>> = dao.observeFolders().map { l -> l.map { it.toDomain() } }
    override fun observeItem(id: String): Flow<LibraryItem?> = dao.observeItem(id).map { it?.toDomain(protector) }
    override suspend fun getItem(id: String): LibraryItem? = dao.getItem(id)?.toDomain(protector)
    override suspend fun upsert(item: LibraryItem) = dao.upsertItem(item.toEntity(protector))
    override suspend fun delete(id: String) = dao.deleteItem(id)

    override suspend fun duplicate(id: String): LibraryItem? {
        val src = dao.getItem(id)?.toDomain(protector) ?: return null
        if (src.unreadable) return null // nothing meaningful to copy, and copying "" would look like data
        val now = clock()
        val copy = src.copy(
            id = newId(), title = if (src.title.startsWith("Copy of ")) src.title else "Copy of ${src.title}",
            createdAt = now, updatedAt = now, favorite = false,
        )
        dao.upsertItem(copy.toEntity(protector))
        return copy
    }

    override suspend fun setFavorite(id: String, favorite: Boolean) = dao.setFavorite(id, favorite, clock())

    override suspend fun rename(id: String, title: String) {
        val t = title.trim()
        require(t.isNotEmpty()) { "A title cannot be empty." }
        dao.rename(id, t.take(MAX_TITLE), clock())
    }

    override suspend fun moveToFolder(id: String, folderId: String?) {
        if (folderId != null && folderId !in dao.allFolderIds()) throw IllegalArgumentException("That folder no longer exists.")
        dao.moveToFolder(id, folderId, clock())
    }

    override suspend fun createFolder(name: String): Folder {
        val folder = Folder(newId(), validFolderName(name), clock())
        dao.upsertFolder(folder.toEntity())
        return folder
    }

    override suspend fun renameFolder(id: String, name: String) = dao.renameFolder(id, validFolderName(name))
    override suspend fun deleteFolder(id: String) = dao.deleteFolder(id) // items are un-filed by the SET_NULL foreign key
    override suspend fun clear(kind: ItemKind, keepFavorites: Boolean) = dao.deleteByKind(kind.name, keepFavorites)

    override suspend fun snapshot(): BackupSnapshot = db.withTransaction {
        BackupSnapshot(dao.allFolders().map { it.toDomain() }, dao.allItems().map { it.toDomain(protector) }.filter { !it.unreadable })
    }

    override suspend fun restore(snapshot: BackupSnapshot, mode: RestoreMode): RestoreSummary = db.withTransaction {
        if (mode == RestoreMode.REPLACE) {
            dao.deleteAllItems(); dao.deleteAllFolders()
        }
        val knownFolders = dao.allFolderIds().toMutableSet()
        val newFolders = snapshot.folders.filter { knownFolders.add(it.id) }
        dao.upsertFolders(newFolders.map { it.toEntity() })

        val knownItems = dao.allItemIds().toHashSet()
        var skipped = 0
        val toInsert = ArrayList<LibraryItem>()
        for (item in snapshot.items) {
            if (!knownItems.add(item.id)) { skipped++; continue }
            // A backup can reference a folder that is not in it: file such items at the top level instead of failing.
            toInsert += if (item.folderId != null && item.folderId !in knownFolders) item.copy(folderId = null) else item
        }
        dao.upsertItems(toInsert.map { it.toEntity(protector) })
        RestoreSummary(itemsAdded = toInsert.size, itemsSkipped = skipped, foldersAdded = newFolders.size)
    }

    /** Encrypts rows that were stored as plaintext by an earlier version but classify as sensitive. Returns how many were secured. */
    override suspend fun encryptLegacySensitive(): Int = db.withTransaction {
        var n = 0
        for (e in dao.allItems()) {
            if (e.content.startsWith(ContentTokens.PREFIX) || !SensitivityClassifier.classify(e.content).isSensitive) continue
            dao.upsertItem(e.copy(content = protector.protect(e.content, e.id)))
            n++
        }
        n
    }

    private fun validFolderName(name: String): String {
        val n = name.trim()
        require(n.isNotEmpty()) { "A folder name cannot be empty." }
        require(n.length <= MAX_FOLDER_NAME) { "A folder name can be at most $MAX_FOLDER_NAME characters." }
        return n
    }

    companion object {
        const val MAX_TITLE = 200
        const val MAX_FOLDER_NAME = 60

        /** Escapes LIKE wildcards so a search for "50%" or "a_b" matches literally; null means "no search". */
        fun likePattern(query: String): String? {
            val q = query.trim()
            if (q.isEmpty()) return null
            val escaped = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
            return "%$escaped%"
        }
    }
}
