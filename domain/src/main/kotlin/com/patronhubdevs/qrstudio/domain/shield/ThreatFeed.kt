package com.patronhubdevs.qrstudio.domain.shield

import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.GZIPInputStream

data class FeedMeta(val entries: Int, val updatedAtMs: Long, val source: String, val etag: String?)

/** Streaming CSV reader for PhishTank's `online-valid.csv` (columns: phish_id,url,phish_detail_url,submission_time,verified,verification_time,online,target). */
object PhishTankCsv {
    private const val MAX_RECORD_CHARS = 16 * 1024

    fun parse(input: InputStream, onUrl: (String) -> Unit): Int {
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8), 64 * 1024)
        var urlCol = 1; var verifiedCol = -1; var onlineCol = -1; var detailCol = -1; var first = true; var accepted = 0
        val field = StringBuilder(); val record = ArrayList<String>(); var inQuotes = false; var recordChars = 0; var skip = false
        fun endField() { record += field.toString(); field.setLength(0) }
        fun endRecord() {
            endField()
            if (first) {
                first = false
                val header = record.map { it.trim().lowercase() }
                if ("url" in header) { urlCol = header.indexOf("url"); verifiedCol = header.indexOf("verified"); onlineCol = header.indexOf("online"); detailCol = header.indexOf("phish_detail_url"); record.clear(); recordChars = 0; skip = false; return }
            }
            if (!skip && record.size > urlCol) {
                val ok = (verifiedCol < 0 || record.getOrNull(verifiedCol)?.trim().equals("yes", true)) && (onlineCol < 0 || record.getOrNull(onlineCol)?.trim().equals("yes", true))
                val u = record[urlCol].trim()
                // This store means "PhishTank-verified phishing". A row that names a different origin (e.g. a community blocklist exported in PhishTank's layout) is not that.
                val detail = if (detailCol >= 0) record.getOrNull(detailCol)?.trim().orEmpty() else ""
                val foreign = detail.startsWith("http", ignoreCase = true) && !detail.contains("phishtank.com", ignoreCase = true)
                if (ok && !foreign && u.startsWith("http", ignoreCase = true)) { onUrl(u); accepted++ }
            }
            record.clear(); recordChars = 0; skip = false
        }
        while (true) {
            val c = reader.read(); if (c < 0) break
            recordChars++
            if (recordChars > MAX_RECORD_CHARS) { skip = true; field.setLength(0) } // hostile or broken record: ignore it, never grow without bound
            val ch = c.toChar()
            when {
                inQuotes -> if (ch == '"') { reader.mark(1); val n = reader.read(); if (n == '"'.code) { if (!skip) field.append('"') } else { inQuotes = false; if (n >= 0) reader.reset() } } else if (!skip) field.append(ch)
                ch == '"' -> inQuotes = true
                ch == ',' -> endField()
                ch == '\n' -> endRecord()
                ch == '\r' -> Unit
                else -> if (!skip) field.append(ch)
            }
        }
        if (field.isNotEmpty() || record.isNotEmpty()) endRecord()
        return accepted
    }
}

/**
 * On-device list of phishing addresses, stored as sorted 128-bit prefixes of SHA-256 over the canonical URL (never the URLs themselves).
 * Written atomically (temp file + rename); a damaged or inconsistent file is treated as empty, never trusted.
 * File format: "PTF1" | count:int | updatedAtMs:long | source:UTF | etag:UTF | count * 16 bytes sorted.
 */
class ThreatFeedStore(private val file: File) {
    private class Snapshot(val meta: FeedMeta, val hashes: ByteArray)
    @Volatile private var cached: Snapshot? = null
    @Volatile private var loaded = false

    fun meta(): FeedMeta? = snapshot()?.meta

    fun contains(keys: List<String>): Boolean {
        val s = snapshot() ?: return false
        return keys.any { binarySearch(s.hashes, hash(it)) }
    }

    @Synchronized fun replace(hashes: Collection<ByteArray>, meta: FeedMeta) {
        val sorted = hashes.distinctBy { it.toList() }.sortedWith { a, b -> compare(a, b, 0) }
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        DataOutputStream(FileOutputStream(tmp).buffered()).use { out ->
            out.writeBytes(MAGIC); out.writeInt(sorted.size); out.writeLong(meta.updatedAtMs); out.writeUTF(meta.source); out.writeUTF(meta.etag ?: "")
            sorted.forEach { out.write(it) }
        }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        cached = null; loaded = false
    }

    /** The server confirmed our copy is still current. */
    @Synchronized fun touch(nowMs: Long) { val s = snapshot() ?: return; replaceRaw(s, nowMs) }

    @Synchronized fun clear() { file.delete(); File(file.parentFile, file.name + ".tmp").delete(); cached = null; loaded = true }

    private fun replaceRaw(s: Snapshot, nowMs: Long) {
        val list = ArrayList<ByteArray>(s.meta.entries); for (i in 0 until s.meta.entries) list += s.hashes.copyOfRange(i * HASH, (i + 1) * HASH)
        replace(list, s.meta.copy(updatedAtMs = nowMs))
    }

    @Synchronized private fun snapshot(): Snapshot? {
        if (loaded) return cached
        loaded = true
        cached = try { read() } catch (e: IOException) { null } catch (e: RuntimeException) { null }
        return cached
    }

    private fun read(): Snapshot? {
        if (!file.isFile || file.length() < 16) return null
        DataInputStream(BufferedInputStream(FileInputStream(file))).use { inp ->
            val magic = ByteArray(4).also { inp.readFully(it) }
            if (String(magic, Charsets.ISO_8859_1) != MAGIC) return null
            val count = inp.readInt(); val updated = inp.readLong(); val source = inp.readUTF(); val etag = inp.readUTF()
            if (count < 0 || count > MAX_ENTRIES || source.length > 300 || etag.length > 300) return null
            val data = ByteArray(count * HASH)
            inp.readFully(data)
            if (inp.read() != -1) return null // trailing bytes: inconsistent file
            return Snapshot(FeedMeta(count, updated, source, etag.ifEmpty { null }), data)
        }
    }

    private fun binarySearch(h: ByteArray, key: ByteArray): Boolean {
        var lo = 0; var hi = h.size / HASH - 1
        while (lo <= hi) { val mid = (lo + hi) ushr 1; val c = compare(h, key, mid * HASH); if (c == 0) return true; if (c < 0) lo = mid + 1 else hi = mid - 1 }
        return false
    }

    private fun compare(a: ByteArray, b: ByteArray, aOff: Int): Int {
        for (i in 0 until HASH) { val x = a[aOff + i].toInt() and 0xFF; val y = b[i].toInt() and 0xFF; if (x != y) return x - y }
        return 0
    }

    companion object {
        const val HASH = 16
        const val MAX_ENTRIES = 5_000_000
        private const val MAGIC = "PTF1"
        fun hash(canonicalKey: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(canonicalKey.toByteArray(Charsets.UTF_8)).copyOf(HASH)
    }
}

sealed interface ImportOutcome {
    data class Imported(val entries: Int) : ImportOutcome
    data class Rejected(val reason: String) : ImportOutcome
}

object ThreatFeedImporter {
    const val MAX_INPUT_BYTES = 256L * 1024 * 1024

    /** Accepts PhishTank CSV, plain or gzip. Replaces the stored list only if at least one entry was found. */
    fun import(input: InputStream, store: ThreatFeedStore, source: String, nowMs: Long, etag: String? = null): ImportOutcome {
        val buffered = BufferedInputStream(input.limited(MAX_INPUT_BYTES))
        buffered.mark(2); val b0 = buffered.read(); val b1 = buffered.read(); buffered.reset()
        val hashes = HashSet<List<Byte>>()
        val out = ArrayList<ByteArray>()
        val accepted = try {
            val data: InputStream = if (b0 == 0x1f && b1 == 0x8b) GZIPInputStream(buffered) else buffered // may throw on a damaged header
            PhishTankCsv.parse(data) { url ->
                val n = UrlNormalizer.normalize(url)
                n.lookupKeys().firstOrNull()?.let { k -> val h = ThreatFeedStore.hash(k); if (hashes.add(h.toList()) && out.size < ThreatFeedStore.MAX_ENTRIES) out += h }
            }
        } catch (e: IOException) { return ImportOutcome.Rejected("The file could not be read (${e.javaClass.simpleName}).") }
        if (accepted == 0 || out.isEmpty()) return ImportOutcome.Rejected("No PhishTank phishing entries were found. This does not look like a PhishTank CSV file (rows from other blocklists are not accepted here; import those as a domain blocklist).")
        store.replace(out, FeedMeta(out.size, nowMs, source, etag))
        return ImportOutcome.Imported(out.size)
    }

    private fun InputStream.limited(max: Long): InputStream = object : InputStream() {
        var n = 0L
        override fun read(): Int { if (n >= max) throw IOException("file too large"); val c = this@limited.read(); if (c >= 0) n++; return c }
        override fun read(b: ByteArray, off: Int, len: Int): Int { if (n >= max) throw IOException("file too large"); val r = this@limited.read(b, off, minOf(len.toLong(), max - n).toInt()); if (r > 0) n += r; return r }
    }
}

/** Offline threat intelligence from the stored PhishTank list. Only a list that is not too old can say "not listed". */
class PhishTankFeedEngine(private val store: ThreatFeedStore, private val clock: () -> Long = System::currentTimeMillis, private val maxAgeMs: Long = 7L * 24 * 3_600_000) : ThreatEngine {
    override val id = ID
    override val name = "PhishTank verified phishing list"
    override val kind = EngineKind.THREAT_INTELLIGENCE
    override val requiresNetwork = false

    override suspend fun analyze(url: NormalizedUrl): EngineResult {
        val now = clock()
        val meta = store.meta() ?: return EngineResult(id, name, kind, Outcome.UNAVAILABLE, detail = "No PhishTank list is stored on this device. Update it online or import a downloaded file in QR Shield settings.", checkedAtMs = now, unavailable = UnavailableReason.NO_DATA)
        val label = "PhishTank list updated ${Instant.ofEpochMilli(meta.updatedAtMs)} (${meta.entries} entries)"
        if (!url.isWeb || !url.valid) return EngineResult(id, name, kind, Outcome.UNAVAILABLE, detail = "Not applicable: not a valid web address.", checkedAtMs = now, unavailable = UnavailableReason.NO_DATA)
        if (store.contains(url.lookupKeys())) return EngineResult(id, name, kind, Outcome.THREAT_CONFIRMED, detail = "This address is on PhishTank's list of community-verified, online phishing sites.", source = label, checkedAtMs = now, threatTypes = listOf("PHISHING"))
        val ageMs = now - meta.updatedAtMs
        if (ageMs > maxAgeMs) return EngineResult(id, name, kind, Outcome.UNAVAILABLE, detail = "The stored list is ${ageMs / 86_400_000L} days old. An address missing from an old list proves little, so it was not used.", source = label, checkedAtMs = now, unavailable = UnavailableReason.STALE)
        return EngineResult(id, name, kind, Outcome.NOTHING_FOUND, detail = "Not on the PhishTank list stored on this device. PhishTank only lists addresses that people reported and the community verified.", source = label, checkedAtMs = now)
    }

    companion object { const val ID = "phishtank-list" }
}

sealed interface FeedUpdateOutcome {
    data class Updated(val entries: Int) : FeedUpdateOutcome
    data object NotModified : FeedUpdateOutcome
    data class TooSoon(val nextAllowedAtMs: Long) : FeedUpdateOutcome
    data object RateLimited : FeedUpdateOutcome
    data class Failed(val reason: String) : FeedUpdateOutcome
}

/**
 * Downloads PhishTank's public list. No scanned URL is involved. Respects the provider's limits: a minimum interval between downloads,
 * conditional requests (ETag), a descriptive User-Agent, and backoff on HTTP 509/429. The (optional) application key goes in the request path,
 * so the transport must never log request URLs.
 */
class PhishTankFeedUpdater(
    private val transport: HttpTransport,
    private val store: ThreatFeedStore,
    private val tempDir: File,
    private val appKey: suspend () -> String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val userAgent: String = "phishtank/patronhubdevs-qrstudio",
    private val minIntervalMs: Long = 6L * 3_600_000,
    private val maxBytes: Long = 96L * 1024 * 1024,
    private val baseUrl: String = "https://data.phishtank.com/data/",
) {
    suspend fun update(force: Boolean = false): FeedUpdateOutcome {
        val now = clock()
        val meta = store.meta()
        if (!force && meta != null && now - meta.updatedAtMs < minIntervalMs) return FeedUpdateOutcome.TooSoon(meta.updatedAtMs + minIntervalMs)
        val key = appKey().trim()
        if (key.isNotEmpty() && !key.matches(Regex("[A-Za-z0-9]{8,128}"))) return FeedUpdateOutcome.Failed("The application key has an unexpected format.")
        val url = baseUrl + (if (key.isEmpty()) "" else "$key/") + "online-valid.csv.gz"
        val headers = LinkedHashMap<String, String>().apply { put("User-Agent", userAgent); put("Accept", "*/*"); meta?.etag?.let { put("If-None-Match", it) } }
        tempDir.mkdirs()
        val tmp = File.createTempFile("phishtank", ".gz", tempDir)
        try {
            val res = try { FileOutputStream(tmp).use { transport.fetch(HttpRequest(url, headers, timeoutMs = 60_000, maxBytes = maxBytes), it) } }
            catch (e: SocketTimeoutException) { return FeedUpdateOutcome.Failed("The download timed out.") }
            catch (e: ResponseTooLargeException) { return FeedUpdateOutcome.Failed("The download was larger than the safety limit and was discarded.") }
            catch (e: IOException) { return FeedUpdateOutcome.Failed("The download failed (${e.javaClass.simpleName}).") }
            return when (res.status) {
                200 -> when (val r = FileInputStream(tmp).use { ThreatFeedImporter.import(it, store, "PhishTank (phishtank.com), operated by Cisco Talos", clock(), res.headers.entries.firstOrNull { e -> e.key.equals("etag", true) }?.value?.take(200)) }) {
                    is ImportOutcome.Imported -> FeedUpdateOutcome.Updated(r.entries)
                    is ImportOutcome.Rejected -> FeedUpdateOutcome.Failed(r.reason)
                }
                304 -> { store.touch(clock()); FeedUpdateOutcome.NotModified }
                509, 429 -> FeedUpdateOutcome.RateLimited
                401, 403 -> FeedUpdateOutcome.Failed("PhishTank rejected the request. Check the application key.")
                else -> FeedUpdateOutcome.Failed("PhishTank answered with HTTP ${res.status}.")
            }
        } finally { tmp.delete() }
    }
}
