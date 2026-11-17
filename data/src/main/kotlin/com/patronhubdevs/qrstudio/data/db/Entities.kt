package com.patronhubdevs.qrstudio.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
)

@Entity(
    tableName = "library_items",
    foreignKeys = [ForeignKey(entity = FolderEntity::class, parentColumns = ["id"], childColumns = ["folderId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("folderId"), Index("createdAt"), Index("kind"), Index("favorite")],
)
data class LibraryItemEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val content: String,
    val format: String,
    val payloadType: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val favorite: Boolean,
    val folderId: String?,
    val styleSpec: String?,
)
