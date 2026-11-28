package com.patronhubdevs.qrstudio.domain.shield

import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

sealed interface DomainBlocklistImportOutcome {
    data class Imported(val meta: DomainBlocklistMeta) : DomainBlocklistImportOutcome
    /** The file is byte-for-byte the same content as the active list (same trailer checksum); nothing was changed. */
    data class AlreadyInstalled(val meta: DomainBlocklistMeta) : DomainBlocklistImportOutcome
    /** [reason] is safe to show. The previously active list, if any, is untouched. */
    data class Rejected(val reason: String) : DomainBlocklistImportOutcome
}

/** Everything the UI needs from the on-device domain blocklist, independent of storage. */
interface DomainBlocklistController {
    suspend fun meta(): DomainBlocklistMeta?
    suspend fun import(uri: String): DomainBlocklistImportOutcome
    suspend fun clear()
}

/** Used where no domain blocklist exists (tests, previews). */
object NoDomainBlocklist : DomainBlocklistController {
    override suspend fun meta(): DomainBlocklistMeta? = null
    override suspend fun import(uri: String) = DomainBlocklistImportOutcome.Rejected("Domain blocklists are not available here.")
    override suspend fun clear() = Unit
}

/**
 * Installs a pre-built DBL1 file (see scripts/build_domain_blocklist.py). The device never parses CSV.
 *
 * Order of operations, each step able to abort without touching the active list:
 *  1. copy the stream to a staging file next to the active file (size-bounded, fsync'd);
 *  2. check header, exact layout and metadata;
 *  3. check the SHA-256 trailer and every record (ascending unique hashes, known categories, declared sources);
 *  4. if the content equals the active list, stop (no duplicate install);
 *  5. atomically rename the staging file over the active file.
 * Only one import runs at a time; a second concurrent call is rejected instead of racing on the staging file.
 */
object DomainBlocklistImporter {
    fun import(input: InputStream, store: DomainBlocklistStore): DomainBlocklistImportOutcome {
        if (!store.importLock.tryLock()) return DomainBlocklistImportOutcome.Rejected("Another blocklist import is already running.")
        val staging = store.stagingFile
        try {
            staging.delete() // leftover of an interrupted import
            staging.absoluteFile.parentFile?.mkdirs()
            copyBounded(input, staging)
            val db = DblFile.open(staging)
            val newSha: String; val entries: Int
            try { db.validateFully(); newSha = db.contentSha256; entries = db.records } finally { db.close() }
            val active = store.meta()
            if (active != null && active.contentSha256 == newSha) return DomainBlocklistImportOutcome.AlreadyInstalled(active)
            store.activate(staging)
            val installed = store.meta()
            return if (installed != null && installed.contentSha256 == newSha && installed.entries == entries) DomainBlocklistImportOutcome.Imported(installed)
            else DomainBlocklistImportOutcome.Rejected("The list could not be activated.")
        } catch (e: DblFormatException) {
            return DomainBlocklistImportOutcome.Rejected(e.message ?: "This is not a valid domain blocklist file.")
        } catch (e: IOException) {
            return DomainBlocklistImportOutcome.Rejected("The file could not be read or stored (${e.javaClass.simpleName}). The previous list was kept.")
        } finally {
            staging.delete() // no-op after a successful rename
            store.importLock.unlock()
        }
    }

    private fun copyBounded(input: InputStream, to: java.io.File) {
        FileOutputStream(to).use { out ->
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf); if (n < 0) break
                total += n
                if (total > DblFormat.MAX_FILE_BYTES) throw DblFormatException("The file is too large to be a domain blocklist.")
                out.write(buf, 0, n)
            }
            out.flush(); out.fd.sync()
        }
    }
}
