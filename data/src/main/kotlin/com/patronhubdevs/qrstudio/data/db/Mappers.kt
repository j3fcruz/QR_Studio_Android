package com.patronhubdevs.qrstudio.data.db

import com.patronhubdevs.qrstudio.domain.crypto.ContentProtector
import com.patronhubdevs.qrstudio.domain.crypto.ContentTokens
import com.patronhubdevs.qrstudio.domain.library.Folder
import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.privacy.SensitivityClassifier
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat

internal inline fun <reified E : Enum<E>> enumOr(name: String, default: E): E =
    enumValues<E>().firstOrNull { it.name == name } ?: default

/** Encrypted rows are recognised by the token prefix; a row that cannot be decrypted comes back flagged [LibraryItem.unreadable] with empty content. */
internal fun LibraryItemEntity.toDomain(protector: ContentProtector): LibraryItem {
    val base = LibraryItem(
        id = id, kind = enumOr(kind, ItemKind.SCANNED), content = content, format = enumOr(format, BarcodeFormat.UNKNOWN),
        payloadType = enumOr(payloadType, PayloadType.TEXT), title = title, createdAt = createdAt, updatedAt = updatedAt,
        favorite = favorite, folderId = folderId, styleSpec = styleSpec,
    )
    if (!content.startsWith(ContentTokens.PREFIX)) return base
    val plain = protector.unprotect(content, id)
    return if (plain == null) base.copy(content = "", sensitive = true, unreadable = true) else base.copy(content = plain, sensitive = true)
}

/** Throws IllegalStateException (never stores plaintext) when the item needs protection and encryption is unavailable. */
internal fun LibraryItem.toEntity(protector: ContentProtector): LibraryItemEntity {
    val needsProtection = sensitive || content.startsWith(ContentTokens.PREFIX) || SensitivityClassifier.classify(content).isSensitive
    return LibraryItemEntity(
        id = id, kind = kind.name, content = if (needsProtection) protector.protect(content, id) else content, format = format.name,
        payloadType = payloadType.name, title = title, createdAt = createdAt, updatedAt = updatedAt, favorite = favorite, folderId = folderId, styleSpec = styleSpec,
    )
}

internal fun FolderEntity.toDomain() = Folder(id, name, createdAt)
internal fun Folder.toEntity() = FolderEntity(id, name, createdAt)
