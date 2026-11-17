package com.patronhubdevs.qrstudio.qr

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.ReaderException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionCapacity
import kotlin.math.max
import kotlin.math.pow

enum class ReadabilityLevel { VERIFIED, WARNING, FAILED }

/** [orientations] = how many of the 4 rotations (0/90/180/270 degrees) the reference decoder read. */
class SizeCheck(val targetPx: Int, val actualPx: Int, val decoded: Boolean, val matches: Boolean, val orientations: Int)

/**
 * Outcome of decoding the RENDERED image with the ZXing reader. "VERIFIED" means "this decoder read it back correctly in
 * our tests", never "every scanner will read it": other apps, cameras, lighting and print quality all matter.
 */
class ReadabilityReport(
    val level: ReadabilityLevel,
    val checks: List<SizeCheck>,
    val blurDecoded: Boolean,
    val contrastRatio: Double,
    val invertedOnly: Boolean,
    val logoAreaFraction: Double,
    val logoAreaLimit: Double,
    val messages: List<String>,
)

object ReadabilityVerifier {
    val TEST_SIZES = listOf(600, 300, 150)
    private const val MIN_CONTRAST_FAIL = 2.0
    private const val MIN_CONTRAST_OK = 3.0

    /**
     * ZXing's locator is orientation-sensitive: some perfectly valid symbols (we hit one with a 49x49 calendar payload)
     * are found at 90/180/270 degrees but not at 0 degrees. People can rotate a phone, so the primary size must be readable in
     * at least this many of the 4 orientations; smaller sizes and the blur test need just one.
     */
    const val MIN_ORIENTATIONS_PRIMARY = 3

    fun verify(layout: QrLayout, style: QrStyle, expectedText: String): ReadabilityReport {
        val messages = ArrayList<String>()
        var level = ReadabilityLevel.VERIFIED
        fun warn(m: String) { messages += m; if (level == ReadabilityLevel.VERIFIED) level = ReadabilityLevel.WARNING }
        fun fail(m: String) { messages += m; level = ReadabilityLevel.FAILED }

        val checks = ArrayList<SizeCheck>()
        var invertedOnly = false
        var firstRender: RenderedQr? = null
        for (px in TEST_SIZES) {
            val img = QrRenderer.render(layout, style, px)
            if (firstRender == null) firstRender = img
            val out = decodeAllOrientations(img, expectedText, allowInverted = true)
            if (out.invertedOnly) invertedOnly = true
            val needed = if (checks.isEmpty()) MIN_ORIENTATIONS_PRIMARY else 1
            checks += SizeCheck(px, img.width, out.readable >= needed && !out.invertedOnly, out.allMatch && out.readable > 0, out.readable)
        }
        val primary = checks.first()
        val blurDecoded = blurredDecodes(firstRender!!, layout, expectedText)
        val contrast = contrastRatio(style.foreground, style.background)
        val limit = ErrorCorrectionCapacity.maxLogoAreaFraction(style.errorCorrection)

        if (invertedOnly) {
            fail("This code can only be read when its colours are inverted. Most scanners cannot do that. Use a dark foreground on a light background.")
        } else if (!primary.decoded) {
            fail("The reference decoder could not read this design. Choose simpler dot or corner styles, higher contrast, a smaller logo, or higher error correction.")
        } else if (!primary.matches) {
            fail("The design decodes to different content than intended. Do not use it.")
        }
        if (contrast < MIN_CONTRAST_FAIL) fail("Foreground and background are too similar (contrast ${fmt(contrast)}:1). Real scanners will struggle.")
        else if (contrast < MIN_CONTRAST_OK) warn("Low contrast (${fmt(contrast)}:1). Aim for at least ${fmt(MIN_CONTRAST_OK)}:1, ideally much higher.")
        if (luminance(style.foreground) > luminance(style.background) && !invertedOnly) {
            warn("The foreground is lighter than the background. Some scanners only read dark-on-light codes.")
        }
        if (level != ReadabilityLevel.FAILED) {
            val smallFail = checks.drop(1).filter { !it.decoded || !it.matches }
            if (smallFail.isNotEmpty()) warn("Not readable when rendered small (${smallFail.joinToString { it.targetPx.toString() + " px" }}). Printing it small may fail.")
            if (!blurDecoded) warn("Not readable under simulated soft focus. Real cameras are rarely perfectly sharp; prefer bolder styles.")
        }
        if (layout.logoAreaFraction > limit) {
            val pct = (layout.logoAreaFraction * 100).toInt()
            warn(if (limit == 0.0) "A logo is not recommended at error-correction level ${style.errorCorrection.name}; it covers about $pct% of the code."
                 else "The logo covers about $pct% of the code, above the conservative limit of ${(limit * 100).toInt()}% for level ${style.errorCorrection.name}.")
        }
        if (style.quietZoneModules < 4) warn("The blank border is below the recommended 4 modules; some scanners need it.")
        if (level == ReadabilityLevel.VERIFIED) {
            messages += "Read back correctly by the ZXing reference decoder at ${checks.size} sizes, in several orientations and under simulated blur. " +
                "Other scanner apps may behave differently; test with the devices that matter."
        }
        return ReadabilityReport(level, checks, blurDecoded, contrast, invertedOnly, layout.logoAreaFraction, limit, messages)
    }

    private class Decode(val text: String?, val invertedOnly: Boolean)

    private class Orientations(val readable: Int, val allMatch: Boolean, val invertedOnly: Boolean)

    private fun decodeAllOrientations(img: RenderedQr, expected: String, allowInverted: Boolean): Orientations {
        var cur = img
        var readable = 0
        var allMatch = true
        var invertedOnly = false
        repeat(4) { rotation ->
            val out = decode(cur, allowInverted = false)
            if (out.text != null) { readable++; if (out.text != expected) allMatch = false }
            else if (allowInverted && readable == 0 && rotation == 0 && decode(cur, allowInverted = true).invertedOnly) invertedOnly = true
            cur = rotate90(cur)
        }
        if (readable > 0) invertedOnly = false
        return Orientations(readable, allMatch, invertedOnly)
    }

    private fun rotate90(img: RenderedQr): RenderedQr {
        val w = img.width; val h = img.height
        val out = IntArray(w * h)
        for (y in 0 until w) for (x in 0 until h) out[y * h + x] = img.argb[(h - 1 - x) * w + y]
        return RenderedQr(h, w, out)
    }

    private fun decode(img: RenderedQr, allowInverted: Boolean): Decode {
        val hints = mapOf(DecodeHintType.CHARACTER_SET to "UTF-8")
        val source = RGBLuminanceSource(img.width, img.height, img.argb)
        try {
            return Decode(QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), hints).text, false)
        } catch (e: ReaderException) { /* fall through */ }
        if (allowInverted) {
            try {
                val t = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source.invert())), hints).text
                return Decode(t, true)
            } catch (e: ReaderException) { /* not readable either way */ }
        }
        return Decode(null, false)
    }

    private fun blurredDecodes(img: RenderedQr, layout: QrLayout, expected: String): Boolean {
        val modulePx = max(1, img.width / layout.totalModules)
        val radius = max(1, modulePx / 3)
        val out = decodeAllOrientations(boxBlur(img, radius), expected, allowInverted = false)
        return out.readable >= 1 && out.allMatch
    }

    /** Separable box blur on all channels, approximating a slightly out-of-focus camera frame. */
    private fun boxBlur(img: RenderedQr, r: Int): RenderedQr {
        val w = img.width; val h = img.height
        fun pass(src: IntArray, horizontal: Boolean): IntArray {
            val dst = IntArray(src.size)
            for (y in 0 until h) for (x in 0 until w) {
                var rs = 0; var gs = 0; var bs = 0; var c = 0
                for (k in -r..r) {
                    val xx = if (horizontal) (x + k).coerceIn(0, w - 1) else x
                    val yy = if (horizontal) y else (y + k).coerceIn(0, h - 1)
                    val p = src[yy * w + xx]
                    rs += (p shr 16) and 0xFF; gs += (p shr 8) and 0xFF; bs += p and 0xFF; c++
                }
                dst[y * w + x] = (0xFF shl 24) or ((rs / c) shl 16) or ((gs / c) shl 8) or (bs / c)
            }
            return dst
        }
        return RenderedQr(w, h, pass(pass(img.argb, true), false))
    }

    /** WCAG relative luminance of an sRGB colour. */
    fun luminance(argb: Int): Double {
        fun lin(c: Int): Double { val s = c / 255.0; return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * lin((argb shr 16) and 0xFF) + 0.7152 * lin((argb shr 8) and 0xFF) + 0.0722 * lin(argb and 0xFF)
    }

    fun contrastRatio(a: Int, b: Int): Double {
        val la = luminance(a); val lb = luminance(b)
        return (max(la, lb) + 0.05) / (kotlin.math.min(la, lb) + 0.05)
    }

    private fun fmt(d: Double) = String.format(java.util.Locale.ROOT, "%.1f", d)
}
