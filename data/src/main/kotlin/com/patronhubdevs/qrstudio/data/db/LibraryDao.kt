package com.patronhubdevs.qrstudio.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @Query(
        """
        SELECT * FROM library_items
        WHERE (:kind IS NULL OR kind = :kind)
          AND (:favoritesOnly = 0 OR favorite = 1)
          AND (:folderId IS NULL OR folderId = :folderId)
          AND (:category IS NULL OR payloadType = :category)
          AND (:pattern IS NULL OR title LIKE :pattern ESCAPE '\' OR content LIKE :pattern ESCAPE '\')
        ORDER BY createdAt DESC, id ASC
        """
    )
    fun observeItems(kind: String?, favoritesOnly: Boolean, folderId: String?, category: String?, pattern: String?): Flow<List<LibraryItemEntity>>

    @Query("SELECT * FROM library_items WHERE id = :id")
    fun observeItem(id: String): Flow<LibraryItemEntity?>

    @Query("SELECT * FROM library_items WHERE id = :id")
    suspend fun getItem(id: String): LibraryItemEntity?

    @Upsert
    suspend fun upsertItem(item: LibraryItemEntity)

    @Upsert
    suspend fun upsertItems(items: List<LibraryItemEntity>)

    @Query("DELETE FROM library_items WHERE id = :id")
    suspend fun deleteItem(id: String)

    @Query("UPDATE library_items SET favorite = :favorite, updatedAt = :now WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean, now: Long)

    @Query("UPDATE library_items SET title = :title, updatedAt = :now WHERE id = :id")
    suspend fun rename(id: String, title: String, now: Long)

    @Query("UPDATE library_items SET folderId = :folderId, updatedAt = :now WHERE id = :id")
    suspend fun moveToFolder(id: String, folderId: String?, now: Long)

    @Query("DELETE FROM library_items WHERE kind = :kind AND (:keepFavorites = 0 OR favorite = 0)")
    suspend fun deleteByKind(kind: String, keepFavorites: Boolean)

    @Query("DELETE FROM library_items")
    suspend fun deleteAllItems()

    @Query("SELECT * FROM library_items ORDER BY createdAt ASC, id ASC")
    suspend fun allItems(): List<LibraryItemEntity>

    @Query("SELECT id FROM library_items")
    suspend fun allItemIds(): List<String>

    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE ASC, id ASC")
    fun observeFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders ORDER BY createdAt ASC, id ASC")
    suspend fun allFolders(): List<FolderEntity>

    @Query("SELECT id FROM folders")
    suspend fun allFolderIds(): List<String>

    @Upsert
    suspend fun upsertFolder(folder: FolderEntity)

    @Upsert
    suspend fun upsertFolders(folders: List<FolderEntity>)

    @Query("UPDATE folders SET name = :name WHERE id = :id")
    suspend fun renameFolder(id: String, name: String)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteFolder(id: String)

    @Query("DELETE FROM folders")
    suspend fun deleteAllFolders()
}
