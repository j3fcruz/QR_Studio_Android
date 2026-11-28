package com.patronhubdevs.qrstudio.domain.shield

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private val PH = Dbl.cats(ThreatCategory.PHISHING)
private val PORN = Dbl.cats(ThreatCategory.PORNOGRAPHY)

private fun res(name: String): ByteArray = DomainBlocklistTest::class.java.getResourceAsStream("/$name")!!.readBytes()

class DomainBlocklistTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun store(name: String = "domains.dbl") = DomainBlocklistStore(File(tmp.root, name))
    private fun load(s: DomainBlocklistStore, bytes: ByteArray) = DomainBlocklistImporter.import(Dbl.stream(bytes), s)
    private fun installed(vararg recs: Dbl.Rec): DomainBlocklistStore = store().also { assertTrue(load(it, Dbl.build(recs.toList())) is DomainBlocklistImportOutcome.Imported) }
    private fun rejected(o: DomainBlocklistImportOutcome): String = (o as? DomainBlocklistImportOutcome.Rejected)?.reason ?: fail("expected Rejected but was $o").let { "" }

    // ---- hostnames and hashing (vectors shared with scripts/test_build_domain_blocklist.py) ---------------------------------------------------------

    @Test fun normalization_matchesTheSharedVectors() {
        @Suppress("UNCHECKED_CAST") val v = MiniJson.parse(String(res("domain-blocklist-vectors.json"), Charsets.UTF_8)) as Map<String, Any?>
        @Suppress("UNCHECKED_CAST") for (pair in v["normalize"] as List<List<Any?>>) assertEquals("input '${pair[0]}'", pair[1], HostNormalizer.normalize(pair[0] as String))
    }

    @Test fun hash_matchesTheSharedVectors_andIsComparedUnsigned() {
        @Suppress("UNCHECKED_CAST") val v = MiniJson.parse(String(res("domain-blocklist-vectors.json"), Charsets.UTF_8)) as Map<String, Any?>
        @Suppress("UNCHECKED_CAST") for ((host, hex) in v["hashes"] as Map<String, String>) assertEquals(host, hex, "%016x".format(DomainHash.of(host)))
        // a hash with the top bit set is a negative Long; ordering in the file is unsigned
        assertTrue(java.lang.Long.compareUnsigned(0x8000000000000000uL.toLong(), 1L) > 0)
    }

    @Test fun normalization_handlesCaseTrailingDotsUrlsAndInternationalNames() {
        assertEquals("example.com", HostNormalizer.normalize("EXAMPLE.Com."))
        assertEquals("example.com", HostNormalizer.normalize("HTTPS://user:pw@Example.com:8443/Path?q=1#f"))
        assertEquals("xn--bcher-kva.de", HostNormalizer.normalize("Bücher.DE"))
        assertNull("IP address", HostNormalizer.normalize("http://192.168.0.1/"))
        assertNull("single label", HostNormalizer.normalize("intranet"))
        assertNull("bad label", HostNormalizer.normalize("a b.example.com"))
        assertNull("overlong host", HostNormalizer.normalize("a".repeat(60) + (".bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb").repeat(5) + ".com"))
        assertNull("garbage", HostNormalizer.normalize("\u0000\u0001"))
    }

    @Test fun candidates_walkParentsFromSpecificToGeneral_neverABareTld_andAreBounded() {
        assertEquals(listOf("a.b.example.com", "b.example.com", "example.com"), HostNormalizer.candidates("a.b.example.com"))
        assertEquals(listOf("example.com"), HostNormalizer.candidates("example.com"))
        val deep = (1..100).joinToString(".") { "l$it" } + ".com"
        val c = HostNormalizer.candidates(deep)
        assertEquals(HostNormalizer.MAX_CANDIDATES, c.size); assertEquals("com", c.last().substringAfterLast('.')); assertTrue(c.all { '.' in it })
        assertEquals("the most specific candidate is the longest", c.maxByOrNull { it.length }, c.first())
    }

    // ---- lookups ---------------------------------------------------------------------------------------------------------------------------------

    @Test fun lookup_exactSubdomainAndParentMatching_andNoFalseMatches() {
        val s = installed(Dbl.Rec("example.com", PH), Dbl.Rec("deep.sub.test.org", PORN))
        assertEquals("example.com", s.lookup("example.com")!!.listedDomain)
        assertEquals("subdomain matches the listed parent", "example.com", s.lookup("a.b.example.com")!!.listedDomain)
        assertEquals("deep.sub.test.org", s.lookup("x.deep.sub.test.org")!!.listedDomain)
        assertNull("the parent of a listed subdomain is not listed", s.lookup("sub.test.org"))
        assertNull("a sibling label is not a subdomain", s.lookup("notexample.com"))
        assertNull("different TLD", s.lookup("example.org"))
        assertNull("only the TLD", s.lookup("com"))
        assertNull("empty", s.lookup(""))
    }

    @Test fun lookup_normalizesUrlsCaseTrailingDotsAndIdn_andIgnoresPaths() {
        val s = installed(Dbl.Rec("example.com", PH), Dbl.Rec("xn--bcher-kva.de", PORN))
        for (raw in listOf("EXAMPLE.COM", "example.com.", "http://example.com/", "https://www.Example.com:8443/a/b?c=d#e", "http://u:p@sub.example.com/x")) assertEquals(raw, "example.com", s.lookup(raw)?.listedDomain)
        assertEquals("xn--bcher-kva.de", s.lookup("https://Bücher.de/pfad")!!.listedDomain)
        assertEquals("xn--bcher-kva.de", s.lookup("shop.xn--bcher-kva.de")!!.listedDomain)
        assertNull("a path that looks like a domain is not a record", s.lookup("http://other.net/example.com"))
        assertNull("a query that looks like a domain is not a record", s.lookup("http://other.net/?u=example.com"))
        assertNull("an IP is not covered", s.lookup("http://1.2.3.4/"))
        assertNull("userinfo is not the host", s.lookup("http://example.com@other.net/"))
    }

    @Test fun lookup_decodesCategoriesAndSources() {
        val s = store()
        load(s, Dbl.build(listOf(Dbl.Rec("multi.example", Dbl.cats(ThreatCategory.PHISHING, ThreatCategory.GENERAL), srcs = 0b11), Dbl.Rec("single.example", PORN, srcs = 0b10)), sources = listOf("HaGeZi", "BlockListProject")))
        val m = s.lookup("multi.example")!!
        assertEquals(setOf(ThreatCategory.PHISHING, ThreatCategory.GENERAL), m.categories); assertEquals(listOf("HaGeZi", "BlockListProject"), m.sources)
        assertEquals(listOf("BlockListProject"), s.lookup("single.example")!!.sources)
    }

    @Test fun duplicateRecordsAreRejected_butDuplicateInputHostsAreMergedByTheBuilder() {
        val h = DomainHash.of("dup.example")
        val bytes = Dbl.assemble(listOf(h, h), listOf(PH, PH), listOf(1, 1))
        assertTrue(rejected(load(store(), bytes)).contains("not in order"))
        // the builder side: Dup.Example and dup.example. in the fixture CSV became one record
        val s = store(); assertTrue(load(s, res("domain-blocklist-fixture.dbl")) is DomainBlocklistImportOutcome.Imported)
        assertEquals(14, s.meta()!!.entries)
        assertEquals(setOf(ThreatCategory.PHISHING, ThreatCategory.SCAM), s.lookup("dup.example")!!.categories)
    }

    // ---- the Python builder and the reader agree --------------------------------------------------------------------------------------------------

    @Test fun builderFixture_isReadCorrectly_endToEnd() {
        val s = store(); val out = load(s, res("domain-blocklist-fixture.dbl")) as DomainBlocklistImportOutcome.Imported
        assertEquals("fixture-1", out.meta.version); assertEquals(1_795_133_019_000L, out.meta.builtAtMs); assertTrue(s.verifyIntegrity())
        assertEquals(listOf("BlockListProject", "HaGeZi", "Phishing.Database", "StevenBlack"), out.meta.sources)
        fun cats(h: String) = s.lookup(h)!!.categories
        assertEquals(setOf(ThreatCategory.PHISHING), cats("evil-phish.example")); assertEquals(setOf(ThreatCategory.SCAM), cats("scam-shop.example"))
        assertEquals(setOf(ThreatCategory.MALWARE), cats("malware-host.example")); assertEquals(setOf(ThreatCategory.PORNOGRAPHY), cats("porn-site.example"))
        assertEquals(setOf(ThreatCategory.GAMBLING), cats("casino.example")); assertEquals(setOf(ThreatCategory.CONTENT_COMBINED), cats("mixed.example"))
        assertEquals(setOf(ThreatCategory.ADVERTISING), cats("adnet.example")); assertEquals(setOf(ThreatCategory.TRACKING), cats("tracker.example"))
        assertEquals(setOf(ThreatCategory.GENERAL), cats("general.example")); assertEquals(setOf(ThreatCategory.THREAT_INTEL), cats("ti.example"))
        assertEquals(setOf(ThreatCategory.PHISHING, ThreatCategory.GENERAL), cats("both.example"))
        assertEquals(listOf("HaGeZi", "Phishing.Database"), s.lookup("evil-phish.example")!!.sources)
        assertNotNull("IDN host stored as punycode", s.lookup("https://bücher-bad.de/"))
        assertNotNull("URL-form row was reduced to its host", s.lookup("urlform.example"))
        assertNull("IP rows are skipped by the builder", s.lookup("1.2.3.4")); assertNull("PhishTank-only rows are excluded", s.lookup("phishtank-row.example"))
    }

    // ---- import: validation, rollback, duplicates ----------------------------------------------------------------------------------------------------

    @Test fun import_validFile_reportsDatasetVersionSizeSourceAndTime() {
        val s = store(); val bytes = Dbl.build(listOf(Dbl.Rec("a.example", PH), Dbl.Rec("b.example", PORN)), dataset = "My list", version = "2026.11.20")
        val m = (load(s, bytes) as DomainBlocklistImportOutcome.Imported).meta
        assertEquals(2, m.entries); assertEquals("My list", m.dataset); assertEquals("2026.11.20", m.version); assertEquals(bytes.size.toLong(), m.sizeBytes)
        assertEquals(listOf("HaGeZi", "BlockListProject"), m.sources); assertEquals(1_795_000_000_000L, m.builtAtMs); assertTrue(m.importedAtMs > 0); assertEquals(64, m.contentSha256.length)
        assertEquals(m, s.meta()); assertFalse("no staging file is left behind", File(tmp.root, "domains.dbl.tmp").exists())
    }

    @Test fun import_sameContentTwice_isRecognisedAndChangesNothing() {
        val s = store(); val bytes = Dbl.build(listOf(Dbl.Rec("a.example", PH)))
        val first = (load(s, bytes) as DomainBlocklistImportOutcome.Imported).meta
        val before = File(tmp.root, "domains.dbl").lastModified()
        Thread.sleep(20)
        val second = load(s, bytes.copyOf()); assertTrue("$second", second is DomainBlocklistImportOutcome.AlreadyInstalled); assertEquals(first, s.meta()); assertEquals(before, File(tmp.root, "domains.dbl").lastModified())
    }

    @Test fun import_newerContentReplacesTheOldList() {
        val s = installed(Dbl.Rec("old.example", PH))
        val out = load(s, Dbl.build(listOf(Dbl.Rec("new.example", PORN)), version = "2"))
        assertTrue(out is DomainBlocklistImportOutcome.Imported); assertNull(s.lookup("old.example")); assertNotNull(s.lookup("new.example")); assertEquals("2", s.meta()!!.version)
    }

    @Test fun import_everyKindOfDamage_isRejected_andTheActiveListSurvives() {
        val s = installed(Dbl.Rec("keep.example", PH))
        val good = Dbl.build(listOf(Dbl.Rec("x.example", PH), Dbl.Rec("y.example", PORN), Dbl.Rec("z.example", PH)))
        val hoff = 40 + java.nio.ByteBuffer.wrap(good).getInt(12) // header (40) + metadata length
        val attrsOff = hoff + 8 * 3
        val cases = linkedMapOf<String, ByteArray>(
            "empty" to ByteArray(0), "garbage" to ByteArray(500) { it.toByte() }, "wrong magic" to good.copyOf().also { it[0] = 'X'.code.toByte() },
            "truncated" to good.copyOf(good.size - 10), "extended" to good + byteArrayOf(0),
            "flipped body bit (checksum)" to good.copyOf().also { it[hoff + 3] = (it[hoff + 3].toInt() xor 1).toByte() },
            "flipped trailer bit" to good.copyOf().also { it[good.size - 1] = (it[good.size - 1].toInt() xor 1).toByte() },
            "unsupported version" to Dbl.assemble(listOf(1L), listOf(PH), listOf(1), formatVersion = 2),
            "unsorted hashes, valid checksum" to Dbl.assemble(listOf(5L, 3L), listOf(PH, PH), listOf(1, 1)),
            "zero category, valid checksum" to Dbl.assemble(listOf(1L), listOf(0), listOf(1)),
            "unknown category bit, valid checksum" to Dbl.assemble(listOf(1L), listOf(1 shl 15), listOf(1)),
            "undeclared source, valid checksum" to Dbl.assemble(listOf(1L), listOf(PH), listOf(0b100)),
            "zero source, valid checksum" to Dbl.assemble(listOf(1L), listOf(PH), listOf(0)),
            "no records" to Dbl.assemble(emptyList(), emptyList(), emptyList()),
            "no sources declared" to Dbl.assemble(listOf(1L), listOf(PH), listOf(1), sources = emptyList()),
            "attribute tampered, checksum refreshed to a bad mask" to good.copyOf().also { it[attrsOff] = 0x7F; Dbl.refreshTrailer(it) },
        )
        for ((name, bytes) in cases) {
            val reason = rejected(load(s, bytes)); assertTrue("$name: reason should be presentable: '$reason'", reason.isNotBlank())
            assertEquals("$name: active list untouched", "keep.example", s.lookup("keep.example")?.listedDomain); assertEquals("$name: still the first dataset", 1, s.meta()!!.entries)
            assertFalse("$name: no staging file", File(tmp.root, "domains.dbl.tmp").exists())
        }
    }

    @Test fun import_corruptChecksum_hasASpecificMessage() {
        val bad = Dbl.build(listOf(Dbl.Rec("x.example", PH))).also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        assertTrue(rejected(load(store(), bad)).contains("checksum"))
        assertTrue(rejected(load(store(), Dbl.assemble(listOf(1L), listOf(PH), listOf(1), formatVersion = 7))).contains("version 7"))
    }

    @Test fun import_interruptedStream_keepsTheOldList_andLeavesNoPartialFile() {
        val s = installed(Dbl.Rec("keep.example", PH))
        val bytes = Dbl.build((1..2000).map { Dbl.Rec("h$it.example", PH) })
        val cut = object : InputStream() {
            var served = 0
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int { if (served >= bytes.size / 2) throw IOException("connection lost"); val n = minOf(len, bytes.size / 2 - served); System.arraycopy(bytes, served, b, off, n); served += n; return n }
        }
        val reason = rejected(DomainBlocklistImporter.import(cut, s)); assertTrue(reason, reason.contains("previous list was kept"))
        assertEquals("keep.example", s.lookup("keep.example")!!.listedDomain); assertNull(s.lookup("h1.example")); assertFalse(File(tmp.root, "domains.dbl.tmp").exists())
        assertTrue("a later good import still works", load(s, bytes) is DomainBlocklistImportOutcome.Imported)
    }

    @Test fun import_staleStagingFileFromACrashedImport_isIgnoredAndRemoved() {
        val s = installed(Dbl.Rec("keep.example", PH))
        File(tmp.root, "domains.dbl.tmp").writeBytes(ByteArray(1000) { 7 })
        assertEquals("keep.example", s.lookup("keep.example")!!.listedDomain)
        assertTrue(load(s, Dbl.build(listOf(Dbl.Rec("next.example", PH)), version = "9")) is DomainBlocklistImportOutcome.Imported); assertFalse(File(tmp.root, "domains.dbl.tmp").exists())
        // and a fresh store opened on a directory holding only a stale staging file reports "not installed" and cleans it
        val d2 = tmp.newFolder(); File(d2, "x.dbl.tmp").writeBytes(ByteArray(10)); val s2 = DomainBlocklistStore(File(d2, "x.dbl")); assertNull(s2.meta()); assertFalse(File(d2, "x.dbl.tmp").exists())
    }

    @Test fun activationFailure_rollsBack_theOldListStaysActiveAndUsable() {
        val s = installed(Dbl.Rec("keep.example", PH))
        assertNotNull(s.lookup("keep.example")) // channel open
        try { s.activate(File(tmp.root, "does-not-exist.tmp")); fail("expected the move to fail") } catch (e: IOException) { /* expected */ }
        assertEquals("keep.example", s.lookup("keep.example")!!.listedDomain); assertEquals(1, s.meta()!!.entries)
    }

    @Test fun import_tooLarge_isRejectedWithoutKeepingAnything() {
        val s = installed(Dbl.Rec("keep.example", PH))
        val endless = object : InputStream() { override fun read(): Int = 0; override fun read(b: ByteArray, off: Int, len: Int): Int = len }
        assertTrue(rejected(DomainBlocklistImporter.import(endless, s)).contains("too large")); assertEquals("keep.example", s.lookup("keep.example")!!.listedDomain); assertFalse(File(tmp.root, "domains.dbl.tmp").exists())
    }

    @Test fun import_whileAnotherImportRuns_isRejectedInsteadOfRacing() {
        val s = store(); val gate = CountDownLatch(1); val started = CountDownLatch(1)
        val blocked = object : InputStream() { override fun read(): Int = -1; override fun read(b: ByteArray, off: Int, len: Int): Int { started.countDown(); gate.await(10, TimeUnit.SECONDS); return -1 } }
        val pool = Executors.newSingleThreadExecutor()
        try {
            val first = pool.submit<DomainBlocklistImportOutcome> { DomainBlocklistImporter.import(blocked, s) }
            assertTrue(started.await(10, TimeUnit.SECONDS))
            assertTrue(rejected(load(s, Dbl.build(listOf(Dbl.Rec("a.example", PH))))).contains("already running"))
            gate.countDown(); assertTrue(first.get(10, TimeUnit.SECONDS) is DomainBlocklistImportOutcome.Rejected) // empty stream: not a list
            assertTrue("after the first finished, imports work again", load(s, Dbl.build(listOf(Dbl.Rec("a.example", PH)))) is DomainBlocklistImportOutcome.Imported)
        } finally { gate.countDown(); pool.shutdownNow() }
    }

    @Test fun replacingAndRemoving_theList() {
        val s = installed(Dbl.Rec("a.example", PH))
        assertTrue(s.verifyIntegrity()); s.clear()
        assertNull(s.meta()); assertNull(s.lookup("a.example")); assertFalse(s.verifyIntegrity()); assertFalse(File(tmp.root, "domains.dbl").exists())
        assertTrue("installing again after removal works", load(s, Dbl.build(listOf(Dbl.Rec("b.example", PH)))) is DomainBlocklistImportOutcome.Imported)
        assertNotNull(s.lookup("b.example"))
    }

    @Test fun damagedActiveFileOnDisk_isTreatedAsNotInstalled_andCanBeReplaced() {
        val dir = tmp.newFolder(); val f = File(dir, "d.dbl"); f.writeBytes(ByteArray(2000) { 9 })
        val s = DomainBlocklistStore(f); assertNull(s.meta()); assertNull(s.lookup("a.example"))
        assertTrue(load(s, Dbl.build(listOf(Dbl.Rec("a.example", PH)))) is DomainBlocklistImportOutcome.Imported); assertNotNull(s.lookup("a.example"))
        // a file that is truncated after it was installed is caught on the next load (layout check) and by verifyIntegrity()
        RandomAccessFile(f, "rw").use { it.setLength(it.length() - 5) }
        val reopened = DomainBlocklistStore(f); assertNull(reopened.meta()); assertFalse(reopened.verifyIntegrity())
    }

    @Test fun lookupsDuringReplacement_neverFailAndAlwaysSeeAWholeList() {
        // the same host is listed in both lists with a different category; a torn read would show neither, or a mix
        val s = store()
        val a = Dbl.build(listOf(Dbl.Rec("same.example", PH)), version = "A"); val b = Dbl.build(listOf(Dbl.Rec("same.example", PORN)), version = "B")
        assertTrue(load(s, a) is DomainBlocklistImportOutcome.Imported)
        val stop = java.util.concurrent.atomic.AtomicBoolean(false); val errors = AtomicInteger(); val seen = AtomicInteger()
        val pool = Executors.newFixedThreadPool(4)
        repeat(3) {
            pool.submit {
                while (!stop.get()) {
                    try { val c = s.lookup("same.example")?.categories; if (c != setOf(ThreatCategory.PHISHING) && c != setOf(ThreatCategory.PORNOGRAPHY)) errors.incrementAndGet(); seen.incrementAndGet() } catch (e: Throwable) { errors.incrementAndGet() }
                }
            }
        }
        try { repeat(60) { i -> load(s, if (i % 2 == 0) b else a) } } finally { stop.set(true); pool.shutdown(); pool.awaitTermination(10, TimeUnit.SECONDS) }
        assertTrue("readers ran", seen.get() > 0); assertEquals("every lookup saw exactly one whole list and none failed (${seen.get()} lookups)", 0, errors.get())
    }

    // ---- scale ----------------------------------------------------------------------------------------------------------------------------------------

    @Test fun largeList_oneMillionRecords_isValidatedAndSearchedCorrectly() {
        val rnd = java.util.Random(7); val known = listOf("known-one.example", "sub.known-two.example", "known-three.example")
        val set = java.util.TreeSet<Long> { x, y -> java.lang.Long.compareUnsigned(x, y) }
        known.forEach { set += DomainHash.of(it) }
        while (set.size < 1_000_000) set += rnd.nextLong()
        val hashes = set.toList(); val bytes = Dbl.assemble(hashes, List(hashes.size) { PH }, List(hashes.size) { 1 })
        val s = store(); val out = load(s, bytes); assertTrue("$out", out is DomainBlocklistImportOutcome.Imported); assertEquals(1_000_000, s.meta()!!.entries)
        for (k in known) assertNotNull(k, s.lookup(k))
        assertNotNull("parent of a known host", s.lookup("deeper.sub.known-two.example")); assertNull(s.lookup("known-two.example"))
        for (i in 0 until 5000) assertNull("r$i.invalid.example", s.lookup("r$i.invalid.example"))
        assertTrue(s.verifyIntegrity())
    }
}
