package com.patronhubdevs.qrstudio.domain.shield

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile

class DomainBlocklistEngineTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = 1_795_000_000_000L + 3_600_000L // one hour after the test lists were "built"
    private val allBlocked = DomainBlockPolicy(blockPornography = true, blockGambling = true, blockAdvertising = true, blockTracking = true)

    private fun cat(vararg c: ThreatCategory) = Dbl.cats(*c)
    private fun storeWith(vararg recs: Dbl.Rec, sources: List<String> = listOf("HaGeZi", "BlockListProject")): DomainBlocklistStore {
        val s = DomainBlocklistStore(File(tmp.newFolder(), "d.dbl"))
        assertTrue(DomainBlocklistImporter.import(ByteArrayInputStream(Dbl.build(recs.toList(), sources = sources)), s) is DomainBlocklistImportOutcome.Imported)
        return s
    }
    private fun engine(s: DomainBlocklistStore, p: DomainBlockPolicy = DomainBlockPolicy(), at: Long = now, maxAge: Long = 30L * 24 * 3_600_000) = DomainBlocklistEngine(s, { p }, { at }, maxAge)
    private fun analyze(e: DomainBlocklistEngine, url: String) = runBlocking { e.analyze(UrlNormalizer.normalize(url)) }
    private val fixture get() = storeWith(
        Dbl.Rec("phish.example", cat(ThreatCategory.PHISHING), 0b01), Dbl.Rec("scam.example", cat(ThreatCategory.SCAM), 0b10), Dbl.Rec("mal.example", cat(ThreatCategory.MALWARE), 0b01),
        Dbl.Rec("ti.example", cat(ThreatCategory.THREAT_INTEL), 0b01), Dbl.Rec("porn.example", cat(ThreatCategory.PORNOGRAPHY), 0b11), Dbl.Rec("bet.example", cat(ThreatCategory.GAMBLING), 0b10),
        Dbl.Rec("mix.example", cat(ThreatCategory.CONTENT_COMBINED), 0b10), Dbl.Rec("ads.example", cat(ThreatCategory.ADVERTISING), 0b01), Dbl.Rec("trk.example", cat(ThreatCategory.TRACKING), 0b01),
        Dbl.Rec("gen.example", cat(ThreatCategory.GENERAL), 0b01), Dbl.Rec("both.example", cat(ThreatCategory.PHISHING, ThreatCategory.GENERAL), 0b11),
    )

    // ---- category-specific results ----------------------------------------------------------------------------------------------------------------

    @Test fun securityCategories_areDangerous_andWordedAsAListingNotAVerification() {
        val e = engine(fixture)
        for ((host, type) in listOf("phish.example" to "PHISHING", "scam.example" to "SCAM", "mal.example" to "MALWARE", "ti.example" to "THREAT_INTEL")) {
            val r = analyze(e, "https://$host/login")
            assertEquals(host, Outcome.THREAT_CONFIRMED, r.outcome); assertEquals(listOf(type), r.threatTypes); assertEquals(EngineKind.THREAT_INTELLIGENCE, r.kind)
            assertTrue(r.detail, r.detail.contains("blocklist listing") && r.detail.contains("not an individually verified")); assertFalse(r.detail.lowercase().contains("phishtank"))
        }
        assertEquals("sources are shown", "HaGeZi", analyze(e, "https://phish.example/").categoryMatches.single().sources.single())
    }

    @Test fun pornographyAndGambling_areBlockedCategories_neverThreatsOrPhishing() {
        val e = engine(fixture)
        for (host in listOf("porn.example", "bet.example", "mix.example")) {
            val r = analyze(e, "https://$host/")
            assertEquals(host, Outcome.CATEGORY_BLOCKED, r.outcome); assertTrue("not a threat: ${r.detail}", r.threatTypes.isEmpty())
            assertTrue(r.detail, r.detail.contains("content category, not a reported threat")); assertFalse(r.detail.lowercase().contains("phishing"))
        }
        val r = analyze(e, "https://porn.example/"); assertEquals(ThreatCategory.PORNOGRAPHY, r.categoryMatches.single().category); assertEquals(listOf("HaGeZi", "BlockListProject"), r.categoryMatches.single().sources)
        assertTrue(analyze(e, "https://mix.example/").detail.contains("gambling, pornography or fake news (combined list)"))
    }

    @Test fun advertisingTrackingAndGeneral_areInformationalUnlessTheUserBlocksThem() {
        val off = engine(fixture); val on = engine(fixture, allBlocked)
        for (host in listOf("ads.example", "trk.example")) {
            assertEquals(host, Outcome.INFORMATIONAL_MATCH, analyze(off, "https://$host/").outcome)
            assertEquals(host, Outcome.CATEGORY_BLOCKED, analyze(on, "https://$host/").outcome)
        }
        assertEquals("general lists are never blocked", Outcome.INFORMATIONAL_MATCH, analyze(on, "https://gen.example/").outcome)
        assertTrue(analyze(off, "https://ads.example/").detail.contains("no threat was reported"))
    }

    @Test fun policy_canTurnOffPornographyAndGamblingBlocking_butNeverSecurityCategories() {
        val p = DomainBlockPolicy(blockPornography = false, blockGambling = false)
        val e = engine(fixture, p)
        assertEquals(Outcome.INFORMATIONAL_MATCH, analyze(e, "https://porn.example/").outcome); assertEquals(Outcome.INFORMATIONAL_MATCH, analyze(e, "https://bet.example/").outcome)
        assertEquals("combined list follows porn OR gambling", Outcome.INFORMATIONAL_MATCH, analyze(e, "https://mix.example/").outcome)
        assertEquals(Outcome.CATEGORY_BLOCKED, analyze(engine(fixture, DomainBlockPolicy(blockPornography = false, blockGambling = true)), "https://mix.example/").outcome)
        assertEquals(Outcome.THREAT_CONFIRMED, analyze(e, "https://phish.example/").outcome)
        for (c in ThreatCategory.values().filter { it.severity == CategorySeverity.DANGEROUS }) assertEquals(CategorySeverity.DANGEROUS, p.severityOf(c))
    }

    @Test fun mixedCategories_dangerWinsAndTheOthersAreMentioned() {
        val r = analyze(engine(fixture), "https://both.example/")
        assertEquals(Outcome.THREAT_CONFIRMED, r.outcome); assertEquals(listOf("PHISHING"), r.threatTypes); assertEquals(listOf(ThreatCategory.PHISHING), r.categoryMatches.map { it.category })
        assertTrue(r.detail, r.detail.contains("Also listed as general blocklist"))
    }

    @Test fun parentDomainMatches_areExplained_andHttpHttpsAndCaseDoNotMatter() {
        val e = engine(fixture)
        val r = analyze(e, "HTTP://WWW.A.Phish.Example./x?y=1#z"); assertEquals(Outcome.THREAT_CONFIRMED, r.outcome); assertTrue(r.detail, r.detail.contains("a parent domain of www.a.phish.example"))
        assertEquals(Outcome.THREAT_CONFIRMED, analyze(e, "https://phish.example").outcome)
        assertEquals(Outcome.NOTHING_FOUND, analyze(e, "https://example.org/phish.example").outcome)
    }

    // ---- availability, freshness, errors ------------------------------------------------------------------------------------------------------------

    @Test fun noListInstalled_isUnavailable_notClean() {
        val s = DomainBlocklistStore(File(tmp.newFolder(), "d.dbl")); val r = analyze(engine(s), "https://example.com/")
        assertEquals(Outcome.UNAVAILABLE, r.outcome); assertEquals(UnavailableReason.NO_DATA, r.unavailable); assertTrue(r.detail.contains("No domain blocklist"))
    }

    @Test fun nonWebIpAndInvalidAddresses_areNotApplicable_notClean() {
        val e = engine(fixture)
        for (u in listOf("mailto:a@b.example", "http://192.168.1.1/", "http://[::1]/", "javascript:alert(1)", "")) { val r = analyze(e, u); assertEquals(u, Outcome.UNAVAILABLE, r.outcome); assertEquals(u, UnavailableReason.NO_DATA, r.unavailable) }
    }

    @Test fun unlisted_isNothingFound_onlyWhileTheListIsFresh_andHitsAreAlwaysReported() {
        val s = fixture; val day = 24L * 3_600_000
        assertEquals(Outcome.NOTHING_FOUND, analyze(engine(s), "https://clean.example/").outcome)
        val late = now + 40 * day
        val old = analyze(engine(s, at = late), "https://clean.example/"); assertEquals(Outcome.UNAVAILABLE, old.outcome); assertEquals(UnavailableReason.STALE, old.unavailable); assertTrue(old.detail.contains("days old"))
        assertEquals("a hit from an old list is still a hit", Outcome.THREAT_CONFIRMED, analyze(engine(s, at = late), "https://phish.example/").outcome)
    }

    @Test fun unreadableStoredList_isUnavailableWithError_neverClean() {
        val dir = tmp.newFolder(); val f = File(dir, "d.dbl"); val s = DomainBlocklistStore(f)
        assertTrue(DomainBlocklistImporter.import(ByteArrayInputStream(Dbl.build((1..500).map { Dbl.Rec("h$it.example", cat(ThreatCategory.PHISHING)) })), s) is DomainBlocklistImportOutcome.Imported)
        assertEquals(Outcome.NOTHING_FOUND, analyze(engine(s), "https://clean.example/").outcome) // channel is now open
        RandomAccessFile(f, "rw").use { it.setLength(100) } // truncated underneath the open store
        val r = analyze(engine(s), "https://clean.example/"); assertEquals(Outcome.UNAVAILABLE, r.outcome); assertEquals(UnavailableReason.ERROR, r.unavailable)
    }

    // ---- through the whole scan pipeline ----------------------------------------------------------------------------------------------------------

    private fun scan(url: String, vararg engines: ThreatEngine, at: Long = now) = runBlocking { SecurityScanUseCase(engines.toList(), clock = { at }).scan(url) }

    @Test fun verdicts_dangerousVersusBlockedCategoryVersusInformational() {
        val e = engine(fixture)
        val danger = scan("https://phish.example/login", e).assessment
        assertEquals(Verdict.DANGEROUS, danger.verdict); assertEquals(OpenPolicy.BLOCKED_BY_DEFAULT, danger.openPolicy); assertTrue(danger.explanations.joinToString(), danger.explanations.any { it.contains("phishing") && it.contains("HaGeZi") })

        val porn = scan("https://porn.example/", e).assessment
        assertEquals(Verdict.CATEGORY_BLOCKED, porn.verdict); assertEquals("Blocked category", porn.verdict.label); assertEquals(OpenPolicy.BLOCKED_BY_DEFAULT, porn.openPolicy)
        val text = porn.explanations.joinToString(" ") + " " + porn.headline
        assertTrue(text, text.contains("pornography") && text.contains("HaGeZi, BlockListProject") && text.contains("not a reported security threat"))
        assertFalse("never presented as phishing, malware or a scam: $text", listOf("phishing", "malware", "scam").any { text.lowercase().contains(it) })
        assertTrue("the caveat states what it is not: ${porn.caveat}", porn.caveat.contains("not reported as phishing, malware or a scam"))

        val ads = scan("https://ads.example/", e).assessment
        assertEquals("informational matches do not change the verdict", Verdict.NO_KNOWN_THREAT, ads.verdict); assertEquals(OpenPolicy.ALLOWED_WITH_CONFIRMATION, ads.openPolicy)
        assertTrue(ads.explanations.joinToString(), ads.explanations.any { it.contains("advertising") && it.contains("Informational only") })

        assertEquals(Verdict.CATEGORY_BLOCKED, scan("https://ads.example/", engine(fixture, allBlocked)).assessment.verdict)
        assertEquals(Verdict.NO_KNOWN_THREAT, scan("https://clean.example/", e).assessment.verdict)
        assertEquals("with no usable engine the result stays UNKNOWN, not safe", Verdict.UNKNOWN, scan("https://clean.example/", engine(DomainBlocklistStore(File(tmp.newFolder(), "none.dbl")))).assessment.verdict)
    }

    @Test fun dangerousBeatsBlockedCategory_andPhishTankStaysDistinguishable() {
        val dir = tmp.newFolder(); val feed = ThreatFeedStore(File(dir, "pt.bin"))
        val csv = "phish_id,url,phish_detail_url,submission_time,verified,verification_time,online,target\n1,https://porn.example/phished,http://www.phishtank.com/phish_detail.php?phish_id=1,2026-11-01T00:00:00+00:00,yes,2026-11-01T01:00:00+00:00,yes,Other\n"
        assertTrue(ThreatFeedImporter.import(ByteArrayInputStream(csv.toByteArray()), feed, "test", now) is ImportOutcome.Imported)
        val r = scan("https://porn.example/phished", PhishTankFeedEngine(feed, { now }), engine(fixture))
        assertEquals(Verdict.DANGEROUS, r.assessment.verdict)
        val pt = r.engineResults.single { it.engineId == PhishTankFeedEngine.ID }; val dom = r.engineResults.single { it.engineId == DomainBlocklistEngine.ID }
        assertEquals(Outcome.THREAT_CONFIRMED, pt.outcome); assertTrue(pt.detail, pt.detail.contains("PhishTank") && pt.detail.contains("verified")); assertEquals("PhishTank verified phishing list", pt.engineName)
        assertEquals(Outcome.CATEGORY_BLOCKED, dom.outcome); assertEquals("Domain blocklist", dom.engineName)
        val onlyDomain = scan("https://porn.example/other", PhishTankFeedEngine(feed, { now }), engine(fixture)); assertEquals("the exact-URL PhishTank entry does not leak to other URLs", Verdict.CATEGORY_BLOCKED, onlyDomain.assessment.verdict)
    }

    // ---- PhishTank store keeps its meaning ------------------------------------------------------------------------------------------------------------

    @Test fun phishTankImport_rejectsRowsThatCameFromOtherBlocklists() {
        val s = ThreatFeedStore(File(tmp.newFolder(), "pt.bin"))
        val foreign = "phish_id,url,phish_detail_url,submission_time,verified,verification_time,online,target\n" +
            "100000001,http://0----q.tumblr.com/,https://github.com/blocklistproject/Lists,2026-11-20T08:37:05+00:00,yes,2026-07-18T01:36:53+00:00,yes,Pornography\n"
        val out = ThreatFeedImporter.import(ByteArrayInputStream(foreign.toByteArray()), s, "test", now); assertTrue("$out", out is ImportOutcome.Rejected); assertNull(s.meta())
        val mixed = foreign + "9562529,https://www.instagram-login.example/,http://www.phishtank.com/phish_detail.php?phish_id=9562529,2026-11-20T04:03:31+00:00,yes,2026-11-20T04:11:41+00:00,yes,Instagram\n"
        assertEquals(1, (ThreatFeedImporter.import(ByteArrayInputStream(mixed.toByteArray()), s, "test", now) as ImportOutcome.Imported).entries)
    }

    @Test fun settings_exposeThePolicy_withSafeDefaults() {
        val d = ShieldSettings().domainBlockPolicy; assertEquals(DomainBlockPolicy(true, true, false, false), d)
        assertEquals(DomainBlockPolicy(false, true, true, false), ShieldSettings(blockPornography = false, blockAdvertising = true).domainBlockPolicy)
        assertTrue(ShieldSettings(blockTracking = true).toString().contains("tracking=true"))
    }
}
