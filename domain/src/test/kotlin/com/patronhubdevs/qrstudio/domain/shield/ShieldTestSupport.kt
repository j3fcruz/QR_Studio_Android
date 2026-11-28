package com.patronhubdevs.qrstudio.domain.shield

import java.io.IOException
import java.io.OutputStream

/** Mocked providers and transport so every test is deterministic and offline. */
class FakeEngine(
    override val id: String, override val kind: EngineKind, override val requiresNetwork: Boolean,
    private val behavior: suspend (NormalizedUrl) -> EngineResult,
) : ThreatEngine {
    override val name = "Fake $id"
    var calls = 0
    override suspend fun analyze(url: NormalizedUrl): EngineResult { calls++; return behavior(url) }
}

fun result(id: String, kind: EngineKind, outcome: Outcome, indicators: List<Indicator> = emptyList(), score: Int? = null, source: String? = null,
           types: List<String> = emptyList(), reason: UnavailableReason? = null, expires: Long? = null) =
    EngineResult(id, "Fake $id", kind, outcome, indicators, "detail", source, 1L, expires, false, reason, score, types)

fun ind(id: String, s: Strength, pts: Int) = Indicator(id, s, pts, "Title $id", "Why $id")

fun intelClean(id: String = "intel") = result(id, EngineKind.THREAT_INTELLIGENCE, Outcome.NOTHING_FOUND)
fun intelHit(id: String = "intel", source: String? = "Fake feed 2026") = result(id, EngineKind.THREAT_INTELLIGENCE, Outcome.THREAT_CONFIRMED, source = source, types = listOf("SOCIAL_ENGINEERING"))
fun intelDown(id: String = "intel", why: UnavailableReason = UnavailableReason.NETWORK_ERROR) = result(id, EngineKind.THREAT_INTELLIGENCE, Outcome.UNAVAILABLE, reason = why)
fun heur(vararg i: Indicator) = result("local-heuristics", EngineKind.LOCAL_HEURISTIC, if (i.isEmpty()) Outcome.NOTHING_FOUND else Outcome.INDICATORS_FOUND, i.toList())
fun advisory(score: Int) = result("adv", EngineKind.ADVISORY_CLASSIFIER, Outcome.NOTHING_FOUND, score = score)

class MockTransport(private val handler: (HttpRequest, OutputStream) -> HttpResult) : HttpTransport {
    val requests = ArrayList<HttpRequest>()
    override fun fetch(request: HttpRequest, sink: OutputStream): HttpResult { requests += request; return handler(request, sink) }

    companion object {
        fun responding(status: Int, body: String = "", headers: Map<String, String> = emptyMap()) = MockTransport { _, sink -> sink.write(body.toByteArray()); HttpResult(status, headers) }
        fun throwing(t: IOException) = MockTransport { _, _ -> throw t }
    }
}
