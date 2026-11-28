package com.patronhubdevs.qrstudio.feature.shield

/**
 * Passes a scanned address from the scan/library sheets to the Shield tab without putting it in a navigation route (routes can end up in logs).
 * Held in memory only, taken exactly once.
 */
class ShieldHandoff {
    @Volatile private var pending: String? = null
    fun offer(url: String) { pending = url.take(MAX) }
    fun take(): String? { val p = pending; pending = null; return p }
    private companion object { const val MAX = 8192 }
}
