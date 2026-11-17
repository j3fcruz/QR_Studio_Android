package com.patronhubdevs.qrstudio.export

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.patronhubdevs.qrstudio.domain.export.FileNames
import com.patronhubdevs.qrstudio.qr.RenderedQr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Saves through MediaStore (scoped storage: no storage permission) and shares through a FileProvider-backed cache copy.
 * PNGs go to Pictures/PatronHubDevs QR Studio, SVGs to Download/PatronHubDevs QR Studio.
 */
class AndroidQrExporter(private val context: Context, private val clock: () -> Long = System::currentTimeMillis) : QrExporter {

    override suspend fun savePng(image: RenderedQr, baseName: String): String = withContext(Dispatchers.IO) {
        val name = FileNames.withTimestamp(baseName, clock(), "png")
        val bitmap = image.toBitmap()
        try {
            insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, name, "image/png", "Pictures/$FOLDER") { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) throw IOException("PNG encoding failed")
            }
        } finally { bitmap.recycle() }
        "Pictures/$FOLDER/$name"
    }

    override suspend fun saveSvg(svg: String, baseName: String): String = withContext(Dispatchers.IO) {
        val name = FileNames.withTimestamp(baseName, clock(), "svg")
        insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, name, "image/svg+xml", "Download/$FOLDER") { it.write(svg.toByteArray(Charsets.UTF_8)) }
        "Download/$FOLDER/$name"
    }

    override suspend fun sharePng(image: RenderedQr, baseName: String) {
        val uri = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
            val file = File(dir, FileNames.withTimestamp(baseName, clock(), "png"))
            val bitmap = image.toBitmap()
            try { file.outputStream().use { if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("PNG encoding failed") } } finally { bitmap.recycle() }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, null).apply {
            clipData = ClipData.newRawUri("QR code", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun insert(collection: android.net.Uri, name: String, mime: String, relativePath: String, write: (java.io.OutputStream) -> Unit) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("The system refused to create the file.")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("The new file could not be opened.")).use(write)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null) // never leave a half-written file behind
            throw e
        }
    }

    companion object {
        const val FOLDER = "PatronHubDevs QR Studio"
        const val SHARE_DIR = "shared"
        fun clearShareCache(context: Context) { File(context.cacheDir, SHARE_DIR).deleteRecursively() }
    }
}

internal fun RenderedQr.toBitmap(): Bitmap = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)
