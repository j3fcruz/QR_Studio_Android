package com.patronhubdevs.qrstudio.domain.library

import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat
import kotlinx.coroutines.flow.Flow

enum class ItemKind { SCANNED, GENERATED }

data class LibraryItem(
    val id: String,
    val kind: ItemKind,
    val content: String,
    val format: BarcodeFormat,
    val payloadType: PayloadType,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val favorite: Boolean = false,
    val folderId: String? = null,
    /** Encoded style (see the qr module's StyleCodec) for generated codes; null for scans. */
    val styleSpec: String? = null,
)

data class Folder(val id: String, val name: String, val createdAt: Long)

data class LibraryFilter(
    val kind: ItemKind? = null,
    val favoritesOnly: Boolean = false,
    val folderId: String? = null,
    val category: PayloadType? = null,
    val query: String = "",
)

data class BackupSnapshot(val folders: List<Folder>, val items: List<LibraryItem>)

enum class RestoreMode { MERGE, REPLACE }

data class RestoreSummary(val itemsAdded: Int, val itemsSkipped: Int, val foldersAdded: Int)

interface LibraryRepository {
    fun observeItems(filter: LibraryFilter): Flow<List<LibraryItem>>
    fun observeFolders(): Flow<List<Folder>>
    fun observeItem(id: String): Flow<LibraryItem?>
    suspend fun getItem(id: String): LibraryItem?
    suspend fun upsert(item: LibraryItem)
    suspend fun delete(id: String)
    suspend fun duplicate(id: String): LibraryItem?
    suspend fun setFavorite(id: String, favorite: Boolean)
    suspend fun rename(id: String, title: String)
    suspend fun moveToFolder(id: String, folderId: String?)
    suspend fun createFolder(name: String): Folder
    suspend fun renameFolder(id: String, name: String)
    suspend fun deleteFolder(id: String)
    suspend fun clear(kind: ItemKind, keepFavorites: Boolean)
    suspend fun snapshot(): BackupSnapshot
    suspend fun restore(snapshot: BackupSnapshot, mode: RestoreMode): RestoreSummary
}

sealed interface BackupOutcome {
    data class Exported(val itemCount: Int) : BackupOutcome
    data class Restored(val summary: RestoreSummary) : BackupOutcome
    data class Failed(val reason: String) : BackupOutcome
}

/** Reads/writes backups at user-chosen locations. [destination] and [source] are content/file URIs as strings. */
interface BackupService {
    suspend fun export(destination: String): BackupOutcome
    suspend fun restore(source: String, mode: RestoreMode): BackupOutcome
}
