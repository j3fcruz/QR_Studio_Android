package com.patronhubdevs.qrstudio.qr

import java.util.Base64
import java.util.Locale

class SvgResult(val svg: String, val logoEmbedded: Boolean)

/**
 * Exports the same [QrLayout] the pixel renderer uses as a standalone SVG.
 * The payload is deliberately NOT written into the file (no <title>/<desc>/metadata) so sharing an SVG never leaks content as text.
 */
object SvgExporter {
    fun export(layout: QrLayout, style: QrStyle, sizePx: Int = 1024): SvgResult {
        val t = layout.totalModules
        val sb = StringBuilder(layout.shapes.size * 40 + 512)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" ")
        sb.append("viewBox=\"0 0 $t $t\" width=\"$sizePx\" height=\"$sizePx\" role=\"img\" aria-label=\"QR code\">\n")

        var i = 0
        val shapes = layout.shapes
        while (i < shapes.size) {
            val s = shapes[i]
            if (s is Shape.Rect && s.radius == 0.0) {
                // Coalesce a run of same-coloured square rects into ONE path: avoids hairline seams between neighbours.
                val d = StringBuilder()
                var j = i
                while (j < shapes.size) {
                    val r = shapes[j]
                    if (r !is Shape.Rect || r.radius != 0.0 || r.color != s.color) break
                    d.append("M${n(r.x)} ${n(r.y)}h${n(r.w)}v${n(r.h)}h-${n(r.w)}z")
                    j++
                }
                sb.append("<path fill=\"${hex(s.color)}\" d=\"$d\"/>\n")
                i = j
                continue
            }
            when (s) {
                is Shape.Rect -> sb.append("<rect x=\"${n(s.x)}\" y=\"${n(s.y)}\" width=\"${n(s.w)}\" height=\"${n(s.h)}\" rx=\"${n(s.radius)}\" fill=\"${hex(s.color)}\"/>\n")
                is Shape.Circle -> sb.append("<circle cx=\"${n(s.cx)}\" cy=\"${n(s.cy)}\" r=\"${n(s.r)}\" fill=\"${hex(s.color)}\"/>\n")
            }
            i++
        }

        var embedded = false
        val p = layout.logo
        val png = style.logo?.pngBytes
        if (p != null && png != null) {
            val b64 = Base64.getEncoder().encodeToString(png)
            sb.append("<image x=\"${n(p.x)}\" y=\"${n(p.y)}\" width=\"${n(p.side)}\" height=\"${n(p.side)}\" preserveAspectRatio=\"xMidYMid meet\" ")
            sb.append("href=\"data:image/png;base64,$b64\" xlink:href=\"data:image/png;base64,$b64\"/>\n")
            embedded = true
        }
        sb.append("</svg>\n")
        return SvgResult(sb.toString(), embedded)
    }

    private fun hex(argb: Int) = String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF)

    private fun n(d: Double): String {
        if (d == Math.rint(d) && Math.abs(d) < 1e9) return d.toLong().toString()
        return String.format(Locale.ROOT, "%.3f", d).trimEnd('0').trimEnd('.')
    }
}
