package com.patronhubdevs.qrstudio.data.backup

import android.content.ContentResolver
import android.net.Uri
import com.patronhubdevs.qrstudio.domain.crypto.BackupCrypto
import com.patronhubdevs.qrstudio.domain.crypto.BackupDecryptResult
import com.patronhubdevs.qrstudio.domain.library.BackupFileKind
import com.patronhubdevs.qrstudio.domain.library.BackupOutcome
import com.patronhubdevs.qrstudio.domain.library.BackupService
import com.patronhubdevs.qrstudio.domain.library.LibraryRepository
import com.patronhubdevs.qrstudio.domain.library.RestoreMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Reads and writes backups through the Storage Access Framework (URIs chosen by the user), so no storage permission is needed.
 *
 *  - Export WITH a password: everything, including sensitive items, as one authenticated-encrypted file ([BackupCrypto]).
 *  - Export WITHOUT a password: an unencrypted file that deliberately leaves sensitive items out. Plain files are never described as protected.
 *  - Restore decrypts (if needed) and fully validates ([BackupCodec.decode]) BEFORE the database is touched; the database change is one transaction.
 * Password arrays are zeroed after use.
 */
class BackupManager(
    private val resolver: ContentResolver,
    private val library: LibraryRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) : BackupService {

    override suspend fun export(destination: String, passphrase: CharArray?): BackupOutcome = withContext(Dispatchers.IO) {
        try {
            passphrase?.let { p -> BackupCrypto.passwordProblem(p)?.let { return@withContext BackupOutcome.Failed(it) } }
            val snapshot = library.snapshot()
            val sensitiveCount = snapshot.items.count { it.sensitive }
            val toWrite = if (passphrase == null) snapshot.copy(items = snapshot.items.filter { !it.sensitive }) else snapshot
            val json = BackupCodec.encode(toWrite, clock()).toByteArray(Charsets.UTF_8)
            val bytes = if (passphrase != null) BackupCrypto.encrypt(json, passphrase) else json
            val out = resolver.openOutputStream(Uri.parse(destination), "wt") ?: return@withContext BackupOutcome.Failed("The selected location cannot be written to.")
            out.use { it.write(bytes) }
            BackupOutcome.Exported(toWrite.items.size, encrypted = passphrase != null, excludedSensitive = if (passphrase == null) sensitiveCount else 0)
        } catch (e: IOException) {
            BackupOutcome.Failed("The backup could not be written.")
        } catch (e: SecurityException) {
            BackupOutcome.Failed("The app was not allowed to write to that location.")
        } finally {
            passphrase?.fill('\u0000')
        }
    }

    override suspend fun inspect(source: String): BackupFileKind = withContext(Dispatchers.IO) {
        try {
            val head = resolver.openInputStream(Uri.parse(source))?.use { input -> ByteArray(64).let { buf -> buf.copyOf(maxOf(0, input.read(buf))) } }
                ?: return@withContext BackupFileKind.UNREADABLE
            when {
                BackupCrypto.isEncrypted(head) -> BackupFileKind.ENCRYPTED
                head.firstOrNull { !it.toInt().toChar().isWhitespace() }?.toInt()?.toChar() == '{' -> BackupFileKind.PLAIN
                else -> BackupFileKind.UNREADABLE
            }
        } catch (e: IOException) {
            BackupFileKind.UNREADABLE
        } catch (e: SecurityException) {
            BackupFileKind.UNREADABLE
        }
    }

    override suspend fun restore(source: String, mode: RestoreMode, passphrase: CharArray?): BackupOutcome = withContext(Dispatchers.IO) {
        try {
            val input = resolver.openInputStream(Uri.parse(source)) ?: return@withContext BackupOutcome.Failed("The selected file cannot be read.")
            val bytes = input.use { readBounded(it, BackupCodec.MAX_BYTES + ENCRYPTION_OVERHEAD) } ?: return@withContext BackupOutcome.Failed("The file is too large to be a backup.")
            val plaintext: ByteArray = if (BackupCrypto.isEncrypted(bytes)) {
                if (passphrase == null) return@withContext BackupOutcome.PassphraseRequired
                when (val r = BackupCrypto.decrypt(bytes, passphrase)) {
                    is BackupDecryptResult.Ok -> r.plaintext
                    BackupDecryptResult.BadPasswordOrTampered -> return@withContext BackupOutcome.WrongPassphrase
                    BackupDecryptResult.NotEncrypted -> bytes
                    is BackupDecryptResult.Unsupported -> return@withContext BackupOutcome.Failed(r.reason)
                }
            } else bytes
            when (val decoded = BackupCodec.decode(String(plaintext, Charsets.UTF_8))) {
                is BackupDecodeResult.Rejected -> BackupOutcome.Failed(decoded.reason)
                is BackupDecodeResult.Ok -> BackupOutcome.Restored(library.restore(decoded.snapshot, mode))
            }
        } catch (e: IOException) {
            BackupOutcome.Failed("The file could not be read.")
        } catch (e: SecurityException) {
            BackupOutcome.Failed("The app was not allowed to read that file.")
        } catch (e: IllegalStateException) {
            BackupOutcome.Failed("Encryption on this device is unavailable, so nothing was restored.") // sensitive items cannot be stored unencrypted
        } finally {
            passphrase?.fill('\u0000')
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

    private companion object { const val ENCRYPTION_OVERHEAD = 64 }
}
