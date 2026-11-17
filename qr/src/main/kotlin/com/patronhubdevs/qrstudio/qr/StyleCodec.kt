package com.patronhubdevs.qrstudio.qr

import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel
import java.util.Locale

/** Compact, human-readable persistence of a style (without logo pixels), e.g. `fg=FF000000;bg=FFFFFFFF;dots=ROUNDED;...`. */
object StyleCodec {
    class Decoded(val style: QrStyle, val logoFraction: Double)

    fun encode(style: QrStyle): String = listOf(
        "fg=" + hex(style.foreground), "bg=" + hex(style.background), "dots=" + style.dots.name, "corners=" + style.corners.name,
        "ec=" + style.errorCorrection.name, "quiet=" + style.quietZoneModules,
        "logo=" + String.format(Locale.ROOT, "%.3f", style.logo?.sizeFraction ?: 0.0),
    ).joinToString(";")

    /** Tolerant: unknown or invalid parts fall back to defaults; never throws. */
    fun decode(text: String?): Decoded {
        var style = QrStyle()
        var logo = 0.0
        if (text.isNullOrBlank() || text.length > 500) return Decoded(style, logo)
        for (part in text.split(';')) {
            val i = part.indexOf('=')
            if (i <= 0) continue
            val v = part.substring(i + 1).trim()
            when (part.substring(0, i).trim()) {
                "fg" -> parseColor(v)?.let { style = style.copy(foreground = it) }
                "bg" -> parseColor(v)?.let { style = style.copy(background = it) }
                "dots" -> DotStyle.values().firstOrNull { it.name == v }?.let { style = style.copy(dots = it) }
                "corners" -> CornerStyle.values().firstOrNull { it.name == v }?.let { style = style.copy(corners = it) }
                "ec" -> ErrorCorrectionLevel.values().firstOrNull { it.name == v }?.let { style = style.copy(errorCorrection = it) }
                "quiet" -> v.toIntOrNull()?.let { style = style.copy(quietZoneModules = it.coerceIn(0, 16)) }
                "logo" -> v.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { logo = it.coerceIn(0.0, 0.5) }
            }
        }
        return Decoded(style, logo)
    }

    fun hex(argb: Int): String = String.format(Locale.ROOT, "%08X", argb)

    fun parseColor(s: String): Int? {
        val t = s.removePrefix("#")
        val v = t.toLongOrNull(16) ?: return null
        return when (t.length) {
            6 -> (0xFF000000L or v).toInt()
            8 -> (0xFF000000L or (v and 0xFFFFFF)).toInt() // alpha is ignored: opaque colours only
            else -> null
        }
    }
}
