package com.patronhubdevs.qrstudio.data.backup

import android.content.ContentResolver
import android.net.Uri
import com.patronhubdevs.qrstudio.domain.library.BackupOutcome
import com.patronhubdevs.qrstudio.domain.library.BackupService
import com.patronhubdevs.qrstudio.domain.library.LibraryRepository
import com.patronhubdevs.qrstudio.domain.library.RestoreMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Reads and writes backups through the Storage Access Framework (URIs chosen by the user), so no storage permission is needed. */
class BackupManager(
    private val resolver: ContentResolver,
    private val library: LibraryRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) : BackupService {
    override suspend fun export(destination: String): BackupOutcome = withContext(Dispatchers.IO) {
        try {
            val uri = Uri.parse(destination)
            val snapshot = library.snapshot()
            val text = BackupCodec.encode(snapshot, clock())
            val out = resolver.openOutputStream(uri, "wt") ?: return@withContext BackupOutcome.Failed("The selected location cannot be written to.")
            out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            BackupOutcome.Exported(snapshot.items.size)
        } catch (e: IOException) {
            BackupOutcome.Failed("The backup could not be written.")
        } catch (e: SecurityException) {
            BackupOutcome.Failed("The app was not allowed to write to that location.")
        }
    }

    override suspend fun restore(source: String, mode: RestoreMode): BackupOutcome = withContext(Dispatchers.IO) {
        try {
            val input = resolver.openInputStream(Uri.parse(source)) ?: return@withContext BackupOutcome.Failed("The selected file cannot be read.")
            val bytes = input.use { readBounded(it, BackupCodec.MAX_BYTES) } ?: return@withContext BackupOutcome.Failed("The file is too large to be a backup.")
            when (val decoded = BackupCodec.decode(String(bytes, Charsets.UTF_8))) {
                is BackupDecodeResult.Rejected -> BackupOutcome.Failed(decoded.reason)
                is BackupDecodeResult.Ok -> BackupOutcome.Restored(library.restore(decoded.snapshot, mode))
            }
        } catch (e: IOException) {
            BackupOutcome.Failed("The file could not be read.")
        } catch (e: SecurityException) {
            BackupOutcome.Failed("The app was not allowed to read that file.")
        }
    }

    /** Returns null when the stream holds more than [limit] bytes; never buffers more than limit + 1. */
    private fun readBounded(input: java.io.InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > limit) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
