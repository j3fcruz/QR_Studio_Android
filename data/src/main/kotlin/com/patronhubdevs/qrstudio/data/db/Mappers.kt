package com.patronhubdevs.qrstudio.data.db

import com.patronhubdevs.qrstudio.domain.library.Folder
import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat

internal inline fun <reified E : Enum<E>> enumOr(name: String, default: E): E =
    enumValues<E>().firstOrNull { it.name == name } ?: default

internal fun LibraryItemEntity.toDomain() = LibraryItem(
    id = id, kind = enumOr(kind, ItemKind.SCANNED), content = content, format = enumOr(format, BarcodeFormat.UNKNOWN),
    payloadType = enumOr(payloadType, PayloadType.TEXT), title = title, createdAt = createdAt, updatedAt = updatedAt,
    favorite = favorite, folderId = folderId, styleSpec = styleSpec,
)

internal fun LibraryItem.toEntity() = LibraryItemEntity(
    id = id, kind = kind.name, content = content, format = format.name, payloadType = payloadType.name, title = title,
    createdAt = createdAt, updatedAt = updatedAt, favorite = favorite, folderId = folderId, styleSpec = styleSpec,
)

internal fun FolderEntity.toDomain() = Folder(id, name, createdAt)
internal fun Folder.toEntity() = FolderEntity(id, name, createdAt)
