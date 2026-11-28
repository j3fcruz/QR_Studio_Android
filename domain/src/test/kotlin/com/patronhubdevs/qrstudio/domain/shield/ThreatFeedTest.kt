package com.patronhubdevs.qrstudio.domain.shield

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

class ThreatFeedTest {
    private val dir: File = Files.createTempDirectory("feedtest").toFile().also { it.deleteOnExit() }
    private var now = 1_800_000_000_000L
    // Built line by line: the real feed quotes fields that contain commas, quotes and line breaks.
    private val csv = listOf(
        "phish_id,url,phish_detail_url,submission_time,verified,verification_time,online,target",
        "1,https://evil.example/login?id=1,http://www.phishtank.com/phish_detail.php?phish_id=1,2026-11-01T00:00:00+00:00,yes,2026-11-01T01:00:00+00:00,yes,\"Example, Bank \"\"One\"\"\"",
        "2,http://phish.example/a/,http://www.phishtank.com/phish_detail.php?phish_id=2,2026-11-01T00:00:00+00:00,yes,2026-11-01T01:00:00+00:00,yes,Other",
        "3,https://offline.example/,x,2026-11-01T00:00:00+00:00,yes,2026-11-01T01:00:00+00:00,no,Gone",
        "4,https://unverified.example/,x,2026-11-01T00:00:00+00:00,no,,yes,Maybe",
        "5,\"https://quoted.example/a,b\",x,2026-11-01T00:00:00+00:00,yes,2026-11-01T01:00:00+00:00,yes,\"multi",
        "line\"",
    ).joinToString("\n") + "\n"
    private fun gz(s: String) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(s.toByteArray()) } }.toByteArray()
    private fun store(name: String = "feed.bin") = ThreatFeedStore(File(dir, name))
    private fun load(s: ThreatFeedStore, text: String = csv, bytes: ByteArray = text.toByteArray()) = ThreatFeedImporter.import(ByteArrayInputStream(bytes), s, "test", now)
    private fun n(u: String) = UrlNormalizer.normalize(u)

    @Test fun csvParsing_handlesQuotesCommasNewlinesAndFiltersUnverifiedOrOffline() {
        val urls = ArrayList<String>(); PhishTankCsv.parse(ByteArrayInputStream(csv.toByteArray())) { urls += it }
        assertEquals(listOf("https://evil.example/login?id=1", "http://phish.example/a/", "https://quoted.example/a,b"), urls)
        val noHeader = ArrayList<String>(); PhishTankCsv.parse(ByteArrayInputStream("9,https://x.example/,d\r\n10,https://y.example/,d\r\n".toByteArray())) { noHeader += it }
        assertEquals(listOf("https://x.example/", "https://y.example/"), noHeader)
        val big = ArrayList<String>(); PhishTankCsv.parse(ByteArrayInputStream(("1,https://ok.example/,d\n2,https://" + "a".repeat(40_000) + ".example/,d\n3,https://after.example/,d\n").toByteArray())) { big += it }
        assertEquals(listOf("https://ok.example/", "https://after.example/"), big)
    }

    @Test fun import_plainAndGzip_storesHashesNotUrls() {
        val s = store(); val r = load(s) as ImportOutcome.Imported; assertEquals(3, r.entries)
        val file = File(dir, "feed.bin").readBytes(); assertFalse(String(file, Charsets.ISO_8859_1).contains("evil.example"))
        val s2 = store("gz.bin"); assertEquals(3, (load(s2, bytes = gz(csv)) as ImportOutcome.Imported).entries)
        assertEquals(3, s2.meta()!!.entries)
    }

    @Test fun lookups_matchSchemeAndTrailingSlashVariants_butNotUnrelatedAddresses() {
        val s = store(); load(s)
        assertTrue(s.contains(n("https://evil.example/login?id=1").lookupKeys())); assertTrue(s.contains(n("http://evil.example/login?id=1").lookupKeys()))
        assertTrue(s.contains(n("https://phish.example/a").lookupKeys())); assertTrue(s.contains(n("HTTP://PHISH.example:80/a/#x").lookupKeys()))
        for (u in listOf("https://evil.example/", "https://evil.example/login?id=2", "https://offline.example/", "https://unverified.example/", "https://example.com/")) assertFalse(u, s.contains(n(u).lookupKeys()))
    }

    @Test fun nothingUsefulInTheFile_isRejected_andTheStoredListIsKept() {
        val s = store(); load(s)
        for (bad in listOf("", "hello world", "{\"json\":true}", "phish_id,url\n", "a,b,c\n1,ftp://x,y\n")) assertTrue("'$bad'", load(s, bad) is ImportOutcome.Rejected)
        assertEquals(3, s.meta()!!.entries)
        assertTrue(ThreatFeedImporter.import(ByteArrayInputStream(byteArrayOf(0x1f, 0x8b.toByte(), 1, 2, 3)), s, "t", now) is ImportOutcome.Rejected)
    }

    @Test fun persistenceRoundTrip_andDamagedFilesAreTreatedAsEmpty() {
        val file = File(dir, "p.bin"); val a = ThreatFeedStore(file); load(a)
        val b = ThreatFeedStore(file); assertEquals(3, b.meta()!!.entries); assertTrue(b.contains(n("https://phish.example/a/").lookupKeys())); assertFalse(File(dir, "p.bin.tmp").exists())
        val good = file.readBytes()
        for ((label, bytes) in mapOf("truncated" to good.copyOf(good.size - 5), "garbage" to ByteArray(200) { it.toByte() }, "trailing" to good + byteArrayOf(1), "magic" to good.copyOf().also { it[0] = 'X'.code.toByte() }, "empty" to ByteArray(0))) {
            file.writeBytes(bytes); assertNull(label, ThreatFeedStore(file).meta()); assertFalse(label, ThreatFeedStore(file).contains(n("https://phish.example/a/").lookupKeys()))
        }
    }

    @Test fun touchKeepsEntriesButRefreshesTheTime_clearRemovesEverything() {
        val s = store("t.bin"); ThreatFeedImporter.import(ByteArrayInputStream(csv.toByteArray()), s, "src", now, etag = "\"abc\"")
        s.touch(now + 5_000); val m = s.meta()!!; assertEquals(now + 5_000, m.updatedAtMs); assertEquals(3, m.entries); assertEquals("\"abc\"", m.etag); assertEquals("src", m.source)
        assertTrue(s.contains(n("http://phish.example/a/").lookupKeys())); s.clear(); assertNull(s.meta()); assertFalse(File(dir, "t.bin").exists())
    }

    @Test fun engine_distinguishesNoData_hit_cleanAndStale() = runBlocking {
        val s = store("e.bin"); val e = PhishTankFeedEngine(s, { now })
        assertEquals(UnavailableReason.NO_DATA, e.analyze(n("https://example.com/")).unavailable)
        load(s)
        val hit = e.analyze(n("https://evil.example/login?id=1")); assertEquals(Outcome.THREAT_CONFIRMED, hit.outcome); assertTrue(hit.source!!.contains("PhishTank")); assertEquals(listOf("PHISHING"), hit.threatTypes)
        val clean = e.analyze(n("https://example.com/")); assertEquals(Outcome.NOTHING_FOUND, clean.outcome); assertTrue(clean.detail.contains("only lists addresses"))
        now += 8L * 86_400_000
        assertEquals(UnavailableReason.STALE, e.analyze(n("https://example.com/")).unavailable)
        assertEquals("a listed address is still reported from an old list", Outcome.THREAT_CONFIRMED, e.analyze(n("https://evil.example/login?id=1")).outcome)
        assertEquals(UnavailableReason.NO_DATA, e.analyze(n("javascript:alert(1)")).unavailable)
        assertFalse(e.requiresNetwork); assertEquals(EngineKind.THREAT_INTELLIGENCE, e.kind)
    }

    private fun updater(s: ThreatFeedStore, t: HttpTransport, key: String = "", minInterval: Long = 6L * 3_600_000) =
        PhishTankFeedUpdater(t, s, File(dir, "tmp"), { key }, { now }, minIntervalMs = minInterval)

    @Test fun updater_downloadsWithADescriptiveUserAgent_andNoKeyInThePathWhenNoneIsSet() = runBlocking {
        val s = store("u1.bin"); val t = MockTransport { _, o -> o.write(gz(csv)); HttpResult(200, mapOf("ETag" to "\"v1\"")) }
        assertEquals(FeedUpdateOutcome.Updated(3), updater(s, t).update())
        val req = t.requests.single(); assertEquals("https://data.phishtank.com/data/online-valid.csv.gz", req.url); assertTrue(req.headers["User-Agent"]!!.startsWith("phishtank/")); assertNull(req.headers["If-None-Match"])
        assertEquals("\"v1\"", s.meta()!!.etag); assertTrue(File(dir, "tmp").listFiles().orEmpty().isEmpty())
    }

    @Test fun updater_usesTheAppKeyInThePath_validatesItsShape() = runBlocking {
        val s = store("u2.bin"); val t = MockTransport { _, o -> o.write(gz(csv)); HttpResult(200, emptyMap()) }
        updater(s, t, key = "AbCdEf1234567890").update(); assertEquals("https://data.phishtank.com/data/AbCdEf1234567890/online-valid.csv.gz", t.requests.single().url)
        val t2 = MockTransport { _, _ -> HttpResult(200, emptyMap()) }
        assertTrue(updater(store("u3.bin"), t2, key = "../../evil?x=1").update() is FeedUpdateOutcome.Failed); assertTrue(t2.requests.isEmpty())
    }

    @Test fun updater_respectsTheMinimumInterval_conditionalRequests_andBackoff() = runBlocking {
        val s = store("u4.bin"); val t = MockTransport { r, o -> if (r.headers["If-None-Match"] == "\"v1\"") HttpResult(304, emptyMap()) else { o.write(gz(csv)); HttpResult(200, mapOf("etag" to "\"v1\"")) } }
        val u = updater(s, t); u.update()
        val soon = u.update(); assertTrue(soon is FeedUpdateOutcome.TooSoon); assertEquals(1, t.requests.size)
        now += 7L * 3_600_000; assertEquals(FeedUpdateOutcome.NotModified, u.update()); assertEquals("\"v1\"", t.requests.last().headers["If-None-Match"]); assertEquals(now, s.meta()!!.updatedAtMs)
        assertEquals(2, t.requests.size); u.update(force = true); assertEquals(3, t.requests.size)
        assertEquals(FeedUpdateOutcome.RateLimited, updater(store("u5.bin"), MockTransport.responding(509)).update()); assertEquals(FeedUpdateOutcome.RateLimited, updater(store("u6.bin"), MockTransport.responding(429)).update())
    }

    @Test fun updater_failuresNeverDamageTheStoredList() = runBlocking {
        val s = store("u7.bin"); load(s); now += 10L * 3_600_000
        for (t in listOf(MockTransport.responding(403), MockTransport.responding(500), MockTransport.responding(200, "this is not a feed"), MockTransport.throwing(SocketTimeoutException()),
            MockTransport.throwing(IOException("reset")), MockTransport.throwing(ResponseTooLargeException()))) {
            val r = updater(s, t).update(); assertTrue("$r", r is FeedUpdateOutcome.Failed); assertEquals(3, s.meta()!!.entries); assertTrue(File(dir, "tmp").listFiles().orEmpty().isEmpty())
        }
    }

    @Test fun updater_theDownloadLimitIsPassedToTheTransport() = runBlocking {
        val t = MockTransport { _, o -> o.write(gz(csv)); HttpResult(200, emptyMap()) }; updater(store("u8.bin"), t).update()
        assertEquals(96L * 1024 * 1024, t.requests.single().maxBytes); assertTrue(t.requests.single().url.startsWith("https://"))
    }
}
