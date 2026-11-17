package com.patronhubdevs.qrstudio.qr

import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel

enum class DotStyle { SQUARE, ROUNDED, DOTS }

/** Style of the three large corner "eyes". CIRCLE is the most decorative and the least reliably scannable. */
enum class CornerStyle { SQUARE, ROUNDED, CIRCLE }

/**
 * A centre logo. [argb] holds [width]x[height] ARGB pixels (used for PNG rendering and readability checks);
 * [pngBytes] is optional and only needed to embed the logo in SVG exports.
 * [sizeFraction] is the logo's side as a fraction of the symbol's side (not area).
 */
class LogoSpec(val width: Int, val height: Int, val argb: IntArray, val sizeFraction: Double, val pngBytes: ByteArray? = null) {
    init {
        require(width > 0 && height > 0 && argb.size == width * height) { "logo pixel buffer does not match its size" }
    }
}

/** Colours are opaque ARGB ints. Transparency is intentionally unsupported: scanners need solid contrast. */
data class QrStyle(
    val foreground: Int = 0xFF000000.toInt(),
    val background: Int = 0xFFFFFFFF.toInt(),
    val dots: DotStyle = DotStyle.SQUARE,
    val corners: CornerStyle = CornerStyle.SQUARE,
    val errorCorrection: ErrorCorrectionLevel = ErrorCorrectionLevel.M,
    val quietZoneModules: Int = 4,
    val logo: LogoSpec? = null,
)

/** Square module grid, no quiet zone. `true` = dark. */
class QrMatrix(val size: Int, private val bits: BooleanArray) {
    init { require(bits.size == size * size) }
    operator fun get(x: Int, y: Int): Boolean = bits[y * size + x]
    fun contentEquals(other: QrMatrix) = size == other.size && bits.contentEquals(other.bits)
}

class RenderedQr(val width: Int, val height: Int, val argb: IntArray)

class QrTooLargeException(message: String, cause: Throwable? = null) : Exception(message, cause)
