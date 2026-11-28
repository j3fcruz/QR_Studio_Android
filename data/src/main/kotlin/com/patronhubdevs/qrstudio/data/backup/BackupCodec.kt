package com.patronhubdevs.qrstudio.data.backup

import com.patronhubdevs.qrstudio.domain.library.BackupSnapshot
import com.patronhubdevs.qrstudio.domain.library.Folder
import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.privacy.SensitivityClassifier
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
internal data class BackupFile(
    val format: String = FORMAT_ID,
    val version: Int = CURRENT_VERSION,
    val exportedAt: Long,
    val folders: List<BackupFolder> = emptyList(),
    val items: List<BackupItem> = emptyList(),
) {
    companion object {
        const val FORMAT_ID = "patronhubdevs-qrstudio-backup"
        const val CURRENT_VERSION = 1
    }
}

@Serializable
internal data class BackupFolder(val id: String, val name: String, val createdAt: Long)

@Serializable
internal data class BackupItem(
    val id: String, val kind: String, val content: String, val format: String = "UNKNOWN", val payloadType: String = "TEXT",
    val title: String = "", val createdAt: Long, val updatedAt: Long, val favorite: Boolean = false,
    val folderId: String? = null, val styleSpec: String? = null, val sensitive: Boolean = false,
)

sealed interface BackupDecodeResult {
    data class Ok(val snapshot: BackupSnapshot) : BackupDecodeResult
    data class Rejected(val reason: String) : BackupDecodeResult
}

/**
 * JSON backup format (plain text, NOT encrypted: it contains everything that was scanned or created).
 * Decoding treats the file as untrusted input: strict structure, size and count limits, and no partial results.
 */
object BackupCodec {
    const val MAX_BYTES = 20 * 1024 * 1024
    const val MAX_ITEMS = 100_000
    const val MAX_FOLDERS = 5_000
    const val MAX_CONTENT_CHARS = 100_000
    private const val MAX_ID = 128

    private val json = Json {
        ignoreUnknownKeys = true   // forward compatible within the same format version
        isLenient = false
        encodeDefaults = true
        prettyPrint = false
    }

    fun encode(snapshot: BackupSnapshot, exportedAt: Long): String = json.encodeToString(
        BackupFile.serializer(),
        BackupFile(
            exportedAt = exportedAt,
            folders = snapshot.folders.map { BackupFolder(it.id, it.name, it.createdAt) },
            items = snapshot.items.map {
                BackupItem(it.id, it.kind.name, it.content, it.format.name, it.payloadType.name, it.title, it.createdAt, it.updatedAt, it.favorite, it.folderId, it.styleSpec, it.sensitive)
            },
        ),
    )

    fun decode(text: String): BackupDecodeResult {
        if (text.length > MAX_BYTES) return BackupDecodeResult.Rejected("The file is too large to be a backup.")
        val file = try {
            json.decodeFromString(BackupFile.serializer(), text)
        } catch (e: SerializationException) {
            return BackupDecodeResult.Rejected("This is not a valid QR Studio backup.")
        } catch (e: IllegalArgumentException) {
            return BackupDecodeResult.Rejected("This is not a valid QR Studio backup.")
        }
        if (file.format != BackupFile.FORMAT_ID) return BackupDecodeResult.Rejected("This file is not a QR Studio backup.")
        if (file.version > BackupFile.CURRENT_VERSION) return BackupDecodeResult.Rejected("This backup was made by a newer version of the app. Update the app and try again.")
        if (file.version < 1) return BackupDecodeResult.Rejected("Unsupported backup version.")
        if (file.items.size > MAX_ITEMS || file.folders.size > MAX_FOLDERS) return BackupDecodeResult.Rejected("The backup contains too many entries.")

        val folderIds = HashSet<String>()
        val folders = ArrayList<Folder>()
        for (f in file.folders) {
            if (!validId(f.id) || f.name.isBlank() || f.name.length > 200) return BackupDecodeResult.Rejected("The backup contains an invalid folder.")
            if (folderIds.add(f.id)) folders += Folder(f.id, f.name, f.createdAt)
        }
        val itemIds = HashSet<String>()
        val items = ArrayList<LibraryItem>()
        for (i in file.items) {
            if (!validId(i.id)) return BackupDecodeResult.Rejected("The backup contains an invalid entry.")
            if (i.content.length > MAX_CONTENT_CHARS || i.title.length > 1_000 || (i.styleSpec?.length ?: 0) > 500) return BackupDecodeResult.Rejected("The backup contains an oversized entry.")
            val kind = ItemKind.values().firstOrNull { it.name == i.kind } ?: return BackupDecodeResult.Rejected("The backup contains an entry of unknown type.")
            if (!itemIds.add(i.id)) continue // duplicate id inside the file: keep the first
            items += LibraryItem(
                id = i.id, kind = kind, content = i.content,
                format = BarcodeFormat.values().firstOrNull { it.name == i.format } ?: BarcodeFormat.UNKNOWN,
                payloadType = PayloadType.values().firstOrNull { it.name == i.payloadType } ?: PayloadType.TEXT,
                title = i.title, createdAt = i.createdAt, updatedAt = i.updatedAt, favorite = i.favorite,
                folderId = i.folderId?.takeIf { it in folderIds }, styleSpec = i.styleSpec,
                // A file can claim "not sensitive" for content that is: never trust the flag, classify the content as well.
                sensitive = i.sensitive || SensitivityClassifier.classify(i.content).isSensitive,
            )
        }
        return BackupDecodeResult.Ok(BackupSnapshot(folders, items))
    }

    private fun validId(id: String) = id.isNotBlank() && id.length <= MAX_ID && id.none { it.isISOControl() }
}
