package com.patronhubdevs.qrstudio.domain.scan

enum class BarcodeFormat(val label: String, val is2D: Boolean) {
    QR_CODE("QR Code", true),
    AZTEC("Aztec", true),
    DATA_MATRIX("Data Matrix", true),
    PDF_417("PDF417", true),
    CODE_128("Code 128", false),
    CODE_39("Code 39", false),
    CODE_93("Code 93", false),
    CODABAR("Codabar", false),
    EAN_13("EAN-13", false),
    EAN_8("EAN-8", false),
    UPC_A("UPC-A", false),
    UPC_E("UPC-E", false),
    ITF("ITF", false),
    UNKNOWN("Barcode", false),
}

enum class ScanMode { SINGLE, CONTINUOUS }

/** One decoded symbol. [raw] is untrusted input and is never logged. */
data class DetectedCode(val raw: String, val format: BarcodeFormat)

/**
 * Suppresses repeats of the same code within [windowMs] so continuous scanning does not record one
 * physical code dozens of times. Pure logic: the clock is injected for testing.
 */
class ScanDebouncer(private val windowMs: Long = 2_500L, private val clock: () -> Long = System::currentTimeMillis) {
    private val lastSeen = HashMap<DetectedCode, Long>()

    @Synchronized
    fun shouldAccept(code: DetectedCode): Boolean {
        val now = clock()
        lastSeen.entries.removeAll { now - it.value > windowMs * 4 }
        val prev = lastSeen[code]
        lastSeen[code] = now
        return prev == null || now - prev > windowMs
    }

    @Synchronized
    fun reset() = lastSeen.clear()
}

/** Guarantees an `ImageProxy`-like resource is closed exactly once, however many completion callbacks fire. */
class CloseOnce(private val onClose: () -> Unit) {
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)
    fun close(): Boolean {
        if (!closed.compareAndSet(false, true)) return false
        onClose()
        return true
    }
    val isClosed: Boolean get() = closed.get()
}

/** Never-leaks-content description of a payload for logs. */
object LogSafe {
    fun describe(raw: String, format: BarcodeFormat): String = "format=${format.name} length=${raw.length}"
}
