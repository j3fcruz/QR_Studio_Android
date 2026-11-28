package com.patronhubdevs.qrstudio.fakes

import com.patronhubdevs.qrstudio.domain.library.BackupFileKind
import com.patronhubdevs.qrstudio.domain.library.BackupOutcome
import com.patronhubdevs.qrstudio.domain.library.BackupService
import com.patronhubdevs.qrstudio.domain.library.BackupSnapshot
import com.patronhubdevs.qrstudio.domain.library.Folder
import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryFilter
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.library.LibraryRepository
import com.patronhubdevs.qrstudio.domain.library.RestoreMode
import com.patronhubdevs.qrstudio.domain.library.RestoreSummary
import com.patronhubdevs.qrstudio.domain.scan.DetectedCode
import com.patronhubdevs.qrstudio.domain.settings.AppSettings
import com.patronhubdevs.qrstudio.domain.settings.SettingsRepository
import com.patronhubdevs.qrstudio.export.LogoLoader
import com.patronhubdevs.qrstudio.export.QrExporter
import com.patronhubdevs.qrstudio.feature.scan.GalleryDecoder
import com.patronhubdevs.qrstudio.qr.LogoSpec
import com.patronhubdevs.qrstudio.qr.RenderedQr
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeLibraryRepository : LibraryRepository {
    val items = MutableStateFlow<List<LibraryItem>>(emptyList())
    val folders = MutableStateFlow<List<Folder>>(emptyList())
    var failUpserts = false
    private var counter = 0

    override fun observeItems(filter: LibraryFilter): Flow<List<LibraryItem>> = items.map { list ->
        list.filter { i ->
            (filter.kind == null || i.kind == filter.kind) && (!filter.favoritesOnly || i.favorite) &&
                (filter.folderId == null || i.folderId == filter.folderId) && (filter.category == null || i.payloadType == filter.category) &&
                (filter.query.isBlank() || i.title.contains(filter.query.trim(), true) || i.content.contains(filter.query.trim(), true))
        }.sortedByDescending { it.createdAt }
    }

    override fun observeFolders(): Flow<List<Folder>> = folders
    override fun observeItem(id: String): Flow<LibraryItem?> = items.map { l -> l.firstOrNull { it.id == id } }
    override suspend fun getItem(id: String) = items.value.firstOrNull { it.id == id }

    override suspend fun upsert(item: LibraryItem) {
        if (failUpserts) throw IllegalStateException("disk full")
        items.value = items.value.filter { it.id != item.id } + item
    }

    override suspend fun delete(id: String) { items.value = items.value.filter { it.id != id } }

    override suspend fun duplicate(id: String): LibraryItem? {
        val src = getItem(id) ?: return null
        val copy = src.copy(id = "copy-${counter++}", title = "Copy of ${src.title}", favorite = false)
        upsert(copy); return copy
    }

    private fun update(id: String, f: (LibraryItem) -> LibraryItem) { items.value = items.value.map { if (it.id == id) f(it) else it } }
    override suspend fun setFavorite(id: String, favorite: Boolean) = update(id) { it.copy(favorite = favorite) }

    override suspend fun rename(id: String, title: String) {
        require(title.isNotBlank()) { "A title cannot be empty." }
        update(id) { it.copy(title = title.trim()) }
    }

    override suspend fun moveToFolder(id: String, folderId: String?) {
        if (folderId != null && folders.value.none { it.id == folderId }) throw IllegalArgumentException("That folder no longer exists.")
        update(id) { it.copy(folderId = folderId) }
    }

    override suspend fun createFolder(name: String): Folder {
        require(name.isNotBlank()) { "A folder name cannot be empty." }
        return Folder("folder-${counter++}", name.trim(), 0).also { folders.value = folders.value + it }
    }

    override suspend fun renameFolder(id: String, name: String) { folders.value = folders.value.map { if (it.id == id) it.copy(name = name) else it } }

    override suspend fun deleteFolder(id: String) {
        folders.value = folders.value.filter { it.id != id }
        items.value = items.value.map { if (it.folderId == id) it.copy(folderId = null) else it }
    }

    override suspend fun clear(kind: ItemKind, keepFavorites: Boolean) {
        items.value = items.value.filter { !(it.kind == kind && (!keepFavorites || !it.favorite)) }
    }

    override suspend fun encryptLegacySensitive(): Int = 0
    override suspend fun snapshot() = BackupSnapshot(folders.value, items.value)
    override suspend fun restore(snapshot: BackupSnapshot, mode: RestoreMode) = RestoreSummary(0, 0, 0)
}

class FakeSettingsRepository(initial: AppSettings = AppSettings()) : SettingsRepository {
    private val flow = MutableStateFlow(initial)
    override val settings: Flow<AppSettings> = flow
    override suspend fun update(transform: (AppSettings) -> AppSettings) { flow.value = transform(flow.value) }
    val current get() = flow.value
}

class FakeGalleryDecoder(var result: List<DetectedCode> = emptyList(), var error: Exception? = null) : GalleryDecoder {
    override suspend fun decode(uri: String): List<DetectedCode> { error?.let { throw it }; return result }
}

class FakeQrExporter(var error: Exception? = null) : QrExporter {
    val png = ArrayList<Pair<Int, String>>()
    val svg = ArrayList<String>()
    val shared = ArrayList<String>()
    override suspend fun savePng(image: RenderedQr, baseName: String): String { error?.let { throw it }; png += image.width to baseName; return "Pictures/Test/$baseName.png" }
    override suspend fun saveSvg(svg: String, baseName: String): String { error?.let { throw it }; this.svg += svg; return "Download/Test/$baseName.svg" }
    override suspend fun sharePng(image: RenderedQr, baseName: String) { error?.let { throw it }; shared += baseName }
}

class FakeLogoLoader(var returnNull: Boolean = false) : LogoLoader {
    override suspend fun load(uri: String, sizeFraction: Double): LogoSpec? =
        if (returnNull) null else LogoSpec(8, 8, IntArray(64) { 0xFFCC2200.toInt() }, sizeFraction)
}

class FakeBackupService : BackupService {
    var exportResult: BackupOutcome = BackupOutcome.Exported(3)
    var restoreResult: BackupOutcome = BackupOutcome.Restored(RestoreSummary(2, 1, 1))
    var inspectResult: BackupFileKind = BackupFileKind.PLAIN
    /** destination to the password that was supplied (null = unencrypted export). */
    val exports = ArrayList<Pair<String, String?>>()
    val restores = ArrayList<Triple<String, RestoreMode, String?>>()
    override suspend fun export(destination: String, passphrase: CharArray?): BackupOutcome { exports += destination to passphrase?.concatToString(); return exportResult }
    override suspend fun inspect(source: String): BackupFileKind = inspectResult
    override suspend fun restore(source: String, mode: RestoreMode, passphrase: CharArray?): BackupOutcome { restores += Triple(source, mode, passphrase?.concatToString()); return restoreResult }
}
