package com.patronhubdevs.qrstudio.domain.shield

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

/** A domain blocklist file that must not be used. [message] is safe to show to the user. */
class DblFormatException(message: String) : IOException(message)

/** Constants of the DBL1 file format. Byte layout: docs/domain-blocklist-format.md. Keep in sync with scripts/build_domain_blocklist.py. */
object DblFormat {
    const val VERSION = 1
    const val HEADER_SIZE = 40
    const val TRAILER_SIZE = 32
    const val MAX_META_BYTES = 64 * 1024
    const val MAX_RECORDS = 8_000_000
    const val MAX_SOURCES = 8
    /** 3 bytes of attributes + 8 bytes of hash per record, plus header, metadata and trailer. */
    const val MAX_FILE_BYTES = 40L + MAX_META_BYTES + 11L * MAX_RECORDS + 32
    internal val MAGIC = byteArrayOf('D'.code.toByte(), 'B'.code.toByte(), 'L'.code.toByte(), '1'.code.toByte())
}

/**
 * Read-only view of one DBL1 file, using positional reads on a [FileChannel]: nothing but the header, the short metadata block and a few small
 * buffers is ever held on the heap, so a multi-million-record list costs no more memory than an empty one. (A memory map would be faster but cannot be
 * released deterministically: it would block replacing or deleting the file on Windows test machines and, on Android, keeps a file-sized mapping alive.)
 *
 * [open] checks the header, the exact file layout (which catches truncation and appended data) and the metadata. [validateFully] additionally checks the
 * SHA-256 trailer and every record, and is what an import runs before a file may be activated.
 */
internal class DblFile private constructor(
    private val channel: FileChannel,
    val records: Int,
    private val hashesOff: Long,
    private val attrsOff: Long,
    private val trailerOff: Long,
    val sizeBytes: Long,
    val builtAtSec: Long,
    val dataset: String,
    val version: String,
    val sources: List<String>,
    val contentSha256: String,
) : AutoCloseable {

    /** Index of the record whose hash is [hash] (compared as unsigned 64-bit), or -1. */
    fun find(hash: Long): Int {
        val buf = ByteBuffer.allocate(8)
        var lo = 0; var hi = records - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = java.lang.Long.compareUnsigned(readLong(buf, hashesOff + 8L * mid), hash)
            if (c == 0) return mid
            if (c < 0) lo = mid + 1 else hi = mid - 1
        }
        return -1
    }

    /** Category mask (bits 0..15) in the low half and source mask in bits 16..23 of the result. */
    fun attributes(index: Int): Int {
        val b = ByteBuffer.allocate(3)
        readFully(b, attrsOff + 3L * index)
        return ((b.get(0).toInt() and 0xFF) shl 8) or (b.get(1).toInt() and 0xFF) or ((b.get(2).toInt() and 0xFF) shl 16)
    }

    private fun readLong(buf: ByteBuffer, pos: Long): Long { buf.clear(); readFully(buf, pos); return buf.getLong(0) }

    /** Fills [buf] from its position to its limit; callers set both. */
    private fun readFully(buf: ByteBuffer, pos: Long) {
        var p = pos
        while (buf.hasRemaining()) { val n = channel.read(buf, p); if (n < 0) throw DblFormatException("The file ends unexpectedly (it was truncated)."); p += n }
    }

    /** Full integrity check. Throws [DblFormatException] with a user-presentable reason. */
    fun validateFully() {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteBuffer.allocate(64 * 1024)
        var pos = 0L
        while (pos < trailerOff) {
            buf.clear(); buf.limit(minOf(buf.capacity().toLong(), trailerOff - pos).toInt())
            val n = channel.read(buf, pos); if (n < 0) throw DblFormatException("The file ends unexpectedly (it was truncated).")
            digest.update(buf.array(), 0, n); pos += n
        }
        if (hex(digest.digest()) != contentSha256) throw DblFormatException("The checksum does not match: the file is damaged or incomplete.")

        // Hashes strictly ascending (this also proves there are no duplicates and that binary search is valid).
        var prev = 0L
        var index = 0
        val hb = ByteBuffer.allocate(8 * 8192).order(ByteOrder.BIG_ENDIAN)
        while (index < records) {
            val count = minOf(8192, records - index)
            hb.clear(); hb.limit(8 * count); readFully(hb, hashesOff + 8L * index)
            for (k in 0 until count) {
                val h = hb.getLong(8 * k)
                if (index + k > 0 && java.lang.Long.compareUnsigned(h, prev) <= 0) throw DblFormatException("The records are not in order: the file is damaged.")
                prev = h
            }
            index += count
        }
        // Attributes: a known, non-empty category set and a non-empty set of declared sources.
        val sourceMask = (1 shl sources.size) - 1
        val ab = ByteBuffer.allocate(3 * 8192)
        index = 0
        while (index < records) {
            val count = minOf(8192, records - index)
            ab.clear(); ab.limit(3 * count); readFully(ab, attrsOff + 3L * index)
            for (k in 0 until count) {
                val cat = ((ab.get(3 * k).toInt() and 0xFF) shl 8) or (ab.get(3 * k + 1).toInt() and 0xFF)
                val src = ab.get(3 * k + 2).toInt() and 0xFF
                if (cat == 0 || cat and ThreatCategory.KNOWN_MASK.inv() != 0) throw DblFormatException("A record has an unknown category: the file is damaged or from a newer app version.")
                if (src == 0 || src and sourceMask.inv() != 0) throw DblFormatException("A record names an undeclared source: the file is damaged.")
            }
            index += count
        }
    }

    override fun close() { try { channel.close() } catch (e: IOException) { /* nothing useful to do */ } }

    companion object {
        /** Opens [file], verifying header, layout and metadata (not the checksum). Throws [DblFormatException] or [IOException]. */
        fun open(file: File): DblFile {
            val ch = FileChannel.open(file.toPath(), StandardOpenOption.READ)
            try { return parse(ch) } catch (t: Throwable) { try { ch.close() } catch (_: IOException) {}; throw t }
        }

        private fun parse(ch: FileChannel): DblFile {
            val size = ch.size()
            if (size < DblFormat.HEADER_SIZE + DblFormat.TRAILER_SIZE) throw DblFormatException("This is not a domain blocklist file (too short).")
            if (size > DblFormat.MAX_FILE_BYTES) throw DblFormatException("The file is too large to be a domain blocklist.")
            val h = ByteBuffer.allocate(DblFormat.HEADER_SIZE).order(ByteOrder.BIG_ENDIAN)
            read(ch, h, 0)
            val magic = ByteArray(4).also { h.get(it) }
            if (!magic.contentEquals(DblFormat.MAGIC)) throw DblFormatException("This is not a QR Studio domain blocklist file (wrong header).")
            val version = h.getShort(4).toInt() and 0xFFFF
            if (version != DblFormat.VERSION) throw DblFormatException("This blocklist uses file format version $version; this app understands version ${DblFormat.VERSION}.")
            if (h.getShort(6).toInt() != 0 || h.getInt(36) != 0) throw DblFormatException("The header has unexpected data: the file is damaged or from a newer builder.")
            val n = u32(h.getInt(8)); val metaLen = u32(h.getInt(12)); val builtAt = h.getLong(16)
            val hashesOff = u32(h.getInt(24)); val attrsOff = u32(h.getInt(28)); val trailerOff = u32(h.getInt(32))
            if (n < 1 || n > DblFormat.MAX_RECORDS) throw DblFormatException("The file declares an unsupported number of records.")
            if (metaLen > DblFormat.MAX_META_BYTES) throw DblFormatException("The metadata block is too large.")
            if (hashesOff != DblFormat.HEADER_SIZE + metaLen || attrsOff != hashesOff + 8 * n || trailerOff != attrsOff + 3 * n || size != trailerOff + DblFormat.TRAILER_SIZE)
                throw DblFormatException("The file size does not match its header: the file is truncated, extended or damaged.")
            if (builtAt < 0) throw DblFormatException("The header has an invalid build time.")

            val metaBuf = ByteBuffer.allocate(metaLen.toInt()); read(ch, metaBuf, DblFormat.HEADER_SIZE.toLong())
            val meta = parseMeta(metaBuf.array())
            val trailer = ByteBuffer.allocate(DblFormat.TRAILER_SIZE); read(ch, trailer, trailerOff)
            return DblFile(ch, n.toInt(), hashesOff, attrsOff, trailerOff, size, builtAt, meta.dataset, meta.version, meta.sources, hex(trailer.array()))
        }

        private class Meta(val dataset: String, val version: String, val sources: List<String>)

        private fun parseMeta(bytes: ByteArray): Meta {
            val text = try {
                Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            } catch (e: CharacterCodingException) { throw DblFormatException("The metadata is not valid text.") }
            val kv = LinkedHashMap<String, String>()
            for (line in text.split('\n')) {
                if (line.isEmpty()) continue
                val eq = line.indexOf('=')
                if (eq <= 0 || line.any { it.isISOControl() }) throw DblFormatException("The metadata is malformed.")
                if (kv.put(line.substring(0, eq), line.substring(eq + 1)) != null) throw DblFormatException("The metadata repeats a key.")
            }
            if (kv["format"] != DblFormat.VERSION.toString()) throw DblFormatException("The metadata format does not match the file header.")
            val dataset = kv["dataset"]?.takeIf { it.isNotBlank() && it.length <= 200 } ?: throw DblFormatException("The metadata has no dataset name.")
            val version = kv["version"]?.takeIf { it.isNotBlank() && it.length <= 64 } ?: throw DblFormatException("The metadata has no dataset version.")
            val sources = ArrayList<String>()
            while (true) { sources += (kv["source.${sources.size}"] ?: break).also { if (it.isBlank() || it.length > 100) throw DblFormatException("The metadata names an invalid source.") } }
            if (sources.isEmpty() || sources.size > DblFormat.MAX_SOURCES) throw DblFormatException("The metadata lists no usable sources.")
            return Meta(dataset, version, sources)
        }

        private fun read(ch: FileChannel, buf: ByteBuffer, pos: Long) {
            var p = pos
            while (buf.hasRemaining()) { val n = ch.read(buf, p); if (n < 0) throw DblFormatException("The file ends unexpectedly (it was truncated)."); p += n }
            buf.flip()
        }

        private fun u32(v: Int): Long = v.toLong() and 0xFFFFFFFFL
        fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }
    }
}
