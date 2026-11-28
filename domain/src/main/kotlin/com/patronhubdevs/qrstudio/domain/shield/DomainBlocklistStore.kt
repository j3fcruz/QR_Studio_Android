package com.patronhubdevs.qrstudio.domain.shield

import java.io.File
import java.io.IOException
import java.nio.channels.ClosedChannelException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.locks.ReentrantLock

/**
 * The on-device domain blocklist: ONE active DBL1 file, read in place with positional reads (see [DblFile]); no HashSet and no copy of the data on the heap.
 *
 * Safety properties:
 *  - A damaged, truncated or unsupported file on disk is treated as "no list installed", never trusted.
 *  - The active file is only ever replaced by an atomic rename of a fully validated staging file ([DomainBlocklistImporter]); a failed or interrupted
 *    import leaves the active list untouched, and a leftover staging file is deleted on the next load or import.
 *  - Lookups never see a half-written list: they read the old file until the rename, and retry once on the new one if the old channel was closed meanwhile.
 */
class DomainBlocklistStore(private val file: File) {
    private class Snapshot(val db: DblFile, val meta: DomainBlocklistMeta)

    private val lock = Any()
    private var snapshot: Snapshot? = null
    private var loaded = false
    internal val importLock = ReentrantLock()

    internal val stagingFile: File get() = File(file.absoluteFile.parentFile, file.name + ".tmp")

    fun meta(): DomainBlocklistMeta? = current()?.meta

    /**
     * Looks [rawHost] up, then each parent domain (a.b.example.com, b.example.com, example.com; never a bare TLD). [rawHost] may be a host name or a URL;
     * only the host is used, so the URL path is never a record. Returns null when nothing is listed, no list is installed, or the host is not a DNS name
     * (IP literals are not covered by this list).
     * @throws IOException when the stored list cannot be read; callers must not treat that as "not listed".
     */
    @Throws(IOException::class)
    fun lookup(rawHost: String): DomainMatch? {
        val host = HostNormalizer.normalize(rawHost) ?: return null
        val candidates = HostNormalizer.candidates(host)
        repeat(LOOKUP_ATTEMPTS) {
            val s = current() ?: return null
            try {
                for (c in candidates) {
                    val i = s.db.find(DomainHash.of(c))
                    if (i >= 0) return toMatch(s, c, s.db.attributes(i))
                }
                return null
            } catch (e: ClosedChannelException) { /* the list was replaced while we were reading: retry on the new one */ }
        }
        throw IOException("The domain blocklist was replaced repeatedly while reading.")
    }

    private companion object { const val LOOKUP_ATTEMPTS = 5 }

    /** Full integrity check of the ACTIVE file (SHA-256 and every record). False when it is missing or damaged. */
    fun verifyIntegrity(): Boolean {
        val s = current() ?: return false
        return try { s.db.validateFully(); true } catch (e: IOException) { false }
    }

    /** Atomically makes [staged] (already validated by the importer) the active list. On failure the previous list stays active. */
    @Throws(IOException::class)
    internal fun activate(staged: File) {
        synchronized(lock) {
            closeCurrent() // an open channel would block the rename on platforms that lock open files
            try {
                file.absoluteFile.parentFile?.mkdirs()
                Files.move(staged.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } finally { loaded = false } // reopen lazily, from whichever file is now active
        }
    }

    /** Deletes the installed list (and any staging file). */
    fun clear() {
        synchronized(lock) {
            closeCurrent()
            file.delete(); stagingFile.delete()
            loaded = true
        }
    }

    internal fun cleanupStaging() { stagingFile.delete() }

    private fun current(): Snapshot? = synchronized(lock) {
        if (loaded) return snapshot
        loaded = true
        if (!importLock.isLocked) stagingFile.delete() // a leftover from a crashed import; never the file an import is validating right now
        snapshot = try {
            if (!file.isFile) null else DblFile.open(file).let { db ->
                Snapshot(db, DomainBlocklistMeta(db.records, db.dataset, db.version, db.builtAtSec * 1000, file.lastModified(), db.sizeBytes, db.sources, db.contentSha256))
            }
        } catch (e: IOException) { null } catch (e: RuntimeException) { null }
        snapshot
    }

    private fun closeCurrent() { snapshot?.db?.close(); snapshot = null }

    private fun toMatch(s: Snapshot, domain: String, attrs: Int): DomainMatch {
        val sources = s.meta.sources.filterIndexed { i, _ -> attrs shr (16 + i) and 1 != 0 }
        return DomainMatch(domain, ThreatCategory.fromMask(attrs and 0xFFFF), sources)
    }
}
