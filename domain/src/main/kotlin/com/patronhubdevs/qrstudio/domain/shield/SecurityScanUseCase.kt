package com.patronhubdevs.qrstudio.domain.shield

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs the detection engines and aggregates them. Guarantees:
 *  - Online engines run ONLY when [ScanOptions.onlineAllowed] (the user's explicit consent); otherwise they report UNAVAILABLE(DISABLED).
 *  - An engine that times out, throws, is rate limited or is unconfigured yields UNAVAILABLE for that engine; the scan never fails and never
 *    turns a failure into a "safe" result.
 *  - Online answers are cached under a hash key until they expire; expired entries are never served.
 *  - Nothing here opens, fetches or follows the scanned URL.
 */
class SecurityScanUseCase(
    private val engines: List<ThreatEngine>,
    private val cache: ReputationCache = InMemoryReputationCache(),
    private val limiter: QuotaLimiter = QuotaLimiter(),
    private val assessor: ThreatAssessmentEngine = ThreatAssessmentEngine(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val onlineTimeoutMs: Long = 8_000L,
    private val localTimeoutMs: Long = 2_000L,
    private val negativeTtlMs: Long = 30 * 60_000L,
    private val maxPositiveTtlMs: Long = 24 * 3_600_000L,
) {
    suspend fun scan(rawUrl: String, options: ScanOptions = ScanOptions()): SecurityScanResult {
        val url = UrlNormalizer.normalize(rawUrl)
        val results = coroutineScope { engines.map { e -> async { runOne(e, url, options) } }.awaitAll() }
        val now = clock()
        val networkIds = engines.filter { it.requiresNetwork }.map { it.id }.toSet()
        val attempted = options.onlineAllowed && results.any { it.engineId in networkIds && it.unavailable != UnavailableReason.DISABLED && it.unavailable != UnavailableReason.NOT_CONFIGURED }
        return SecurityScanResult(url, results, assessor.assess(url, results), now, onlineAttempted = attempted)
    }

    /** Offline, synchronous: local engines only, no cache writes, no network. Used for list badges and previews. */
    fun quickLocal(rawUrl: String, classifierEnabled: Boolean = true): ThreatAssessment {
        val url = UrlNormalizer.normalize(rawUrl)
        val results = runBlocking {
            engines.filter { !it.requiresNetwork && (classifierEnabled || it.kind != EngineKind.ADVISORY_CLASSIFIER) }.map { e ->
                try { e.analyze(url) } catch (c: CancellationException) { throw c } catch (t: Throwable) { EngineResult.unavailable(e, UnavailableReason.ERROR) }
            }
        }
        return assessor.assess(url, results)
    }

    fun clearCache() = cache.clear()

    private suspend fun runOne(e: ThreatEngine, url: NormalizedUrl, o: ScanOptions): EngineResult {
        val now = clock()
        if (e.requiresNetwork && !o.onlineAllowed) return EngineResult.unavailable(e, UnavailableReason.DISABLED, "Online checks are off. Nothing was sent anywhere.", now)
        if (e.kind == EngineKind.ADVISORY_CLASSIFIER && !o.classifierEnabled) return EngineResult.unavailable(e, UnavailableReason.DISABLED, now = now)
        if (!e.requiresNetwork) return guarded(e, url, localTimeoutMs)

        val key = e.id + ":" + (url.lookupKeys().firstOrNull()?.let { UrlNormalizer.sha256Hex(it) } ?: "none")
        cache.get(key, now)?.let { return it.copy(fromCache = true) }
        if (!limiter.tryAcquire(now)) return EngineResult.unavailable(e, UnavailableReason.RATE_LIMITED, "The app's own request limit was reached; try again later.", now)
        val r = guarded(e, url, onlineTimeoutMs)
        if (r.outcome == Outcome.THREAT_CONFIRMED || r.outcome == Outcome.NOTHING_FOUND) {
            val ttl = if (r.outcome == Outcome.THREAT_CONFIRMED) maxPositiveTtlMs else negativeTtlMs
            val expires = r.expiresAtMs?.coerceAtMost(now + maxPositiveTtlMs) ?: (now + ttl)
            if (expires > now) cache.put(key, r, expires)
        }
        return r
    }

    private suspend fun guarded(e: ThreatEngine, url: NormalizedUrl, timeoutMs: Long): EngineResult = try {
        withTimeoutOrNull(timeoutMs) { e.analyze(url) } ?: EngineResult.unavailable(e, UnavailableReason.TIMEOUT, now = clock())
    } catch (c: CancellationException) { throw c } catch (t: Throwable) {
        EngineResult.unavailable(e, UnavailableReason.ERROR, "Unexpected error (${t.javaClass.simpleName}).", clock())
    }
}
