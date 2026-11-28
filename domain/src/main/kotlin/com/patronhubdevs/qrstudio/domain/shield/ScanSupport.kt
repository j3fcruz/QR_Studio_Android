package com.patronhubdevs.qrstudio.domain.shield

/** Short-lived cache of ONLINE engine answers. Keys are hashes, so the cache never holds the scanned URL itself. */
interface ReputationCache {
    fun get(key: String, nowMs: Long): EngineResult?
    fun put(key: String, result: EngineResult, expiresAtMs: Long)
    fun clear()
    val size: Int
}

class InMemoryReputationCache(private val maxEntries: Int = 500) : ReputationCache {
    private class Entry(val result: EngineResult, val expiresAtMs: Long)
    private val map = LinkedHashMap<String, Entry>()

    @Synchronized override fun get(key: String, nowMs: Long): EngineResult? {
        val e = map[key] ?: return null
        if (nowMs >= e.expiresAtMs) { map.remove(key); return null } // expired entries are never served
        return e.result
    }

    @Synchronized override fun put(key: String, result: EngineResult, expiresAtMs: Long) {
        map.remove(key); map[key] = Entry(result, expiresAtMs)
        while (map.size > maxEntries) map.remove(map.keys.first())
    }

    @Synchronized override fun clear() = map.clear()
    override val size: Int @Synchronized get() = map.size
}

/** Client-side quota so one busy session cannot exhaust an API allowance. Sliding windows for a minute and a day. */
class QuotaLimiter(private val perMinute: Int = 20, private val perDay: Int = 1_000) {
    private val stamps = ArrayDeque<Long>()

    @Synchronized fun tryAcquire(nowMs: Long): Boolean {
        while (stamps.isNotEmpty() && nowMs - stamps.first() >= DAY_MS) stamps.removeFirst()
        if (stamps.size >= perDay) return false
        if (stamps.count { nowMs - it < MINUTE_MS } >= perMinute) return false
        stamps.addLast(nowMs); return true
    }

    private companion object { const val MINUTE_MS = 60_000L; const val DAY_MS = 86_400_000L }
}

/** Log-safe and display-safe descriptions. Full URLs (which can hold tokens) are never logged. */
object UrlRedactor {
    fun forLog(raw: String): String = "url(length=${raw.length})"
}
