package com.patronhubdevs.qrstudio.qr

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Pure-Kotlin rasteriser (no android.graphics), so rendering can be unit-tested and readability-verified on the JVM. */
object QrRenderer {
    /**
     * Renders at an integer number of pixels per module, so output is at most [targetPx] wide
     * (and never smaller than one pixel per module).
     */
    fun render(layout: QrLayout, style: QrStyle, targetPx: Int): RenderedQr {
        val modulePx = max(1, targetPx / layout.totalModules)
        val size = modulePx * layout.totalModules
        val pixels = IntArray(size * size)
        java.util.Arrays.fill(pixels, style.background)
        val scale = modulePx.toDouble()
        for (shape in layout.shapes) fill(pixels, size, shape, scale)
        val placement = layout.logo
        val logo = style.logo
        if (placement != null && logo != null) drawLogo(pixels, size, placement, logo, scale)
        return RenderedQr(size, size, pixels)
    }

    private fun fill(pixels: IntArray, size: Int, shape: Shape, scale: Double) {
        val (x0, y0, x1, y1) = bounds(shape).map { it * scale }
        val minX = max(0, floor(x0).toInt()); val maxX = min(size - 1, ceil(x1).toInt())
        val minY = max(0, floor(y0).toInt()); val maxY = min(size - 1, ceil(y1).toInt())
        val offsets = doubleArrayOf(0.25, 0.75)
        for (py in minY..maxY) for (px in minX..maxX) {
            var hits = 0
            for (oy in offsets) for (ox in offsets) if (inside(shape, (px + ox) / scale, (py + oy) / scale)) hits++
            if (hits == 0) continue
            val idx = py * size + px
            pixels[idx] = if (hits == 4) shape.color else blend(pixels[idx], shape.color, hits / 4.0)
        }
    }

    private fun bounds(s: Shape): List<Double> = when (s) {
        is Shape.Rect -> listOf(s.x, s.y, s.x + s.w, s.y + s.h)
        is Shape.Circle -> listOf(s.cx - s.r, s.cy - s.r, s.cx + s.r, s.cy + s.r)
    }

    private fun inside(s: Shape, x: Double, y: Double): Boolean = when (s) {
        is Shape.Circle -> (x - s.cx) * (x - s.cx) + (y - s.cy) * (y - s.cy) <= s.r * s.r
        is Shape.Rect -> {
            if (x < s.x || x > s.x + s.w || y < s.y || y > s.y + s.h) false
            else if (s.radius <= 0.0) true
            else {
                val dx = max(max(s.x + s.radius - x, x - (s.x + s.w - s.radius)), 0.0)
                val dy = max(max(s.y + s.radius - y, y - (s.y + s.h - s.radius)), 0.0)
                dx * dx + dy * dy <= s.radius * s.radius
            }
        }
    }

    private fun blend(dst: Int, src: Int, a: Double): Int {
        fun ch(shift: Int): Int {
            val d = (dst ushr shift) and 0xFF; val s = (src ushr shift) and 0xFF
            return (d + (s - d) * a).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun drawLogo(pixels: IntArray, size: Int, p: LogoPlacement, logo: LogoSpec, scale: Double) {
        val side = p.side * scale
        val fit = min(side / logo.width, side / logo.height)
        val w = logo.width * fit; val h = logo.height * fit
        val left = p.x * scale + (side - w) / 2; val top = p.y * scale + (side - h) / 2
        for (py in max(0, floor(top).toInt())..min(size - 1, ceil(top + h).toInt() - 1)) {
            for (px in max(0, floor(left).toInt())..min(size - 1, ceil(left + w).toInt() - 1)) {
                val sx = ((px + 0.5 - left) / fit - 0.5).coerceIn(0.0, logo.width - 1.0)
                val sy = ((py + 0.5 - top) / fit - 0.5).coerceIn(0.0, logo.height - 1.0)
                val c = bilinear(logo, sx, sy)
                val alpha = (c ushr 24) / 255.0
                if (alpha > 0) pixels[py * size + px] = blend(pixels[py * size + px], c, alpha)
            }
        }
    }

    private fun bilinear(logo: LogoSpec, x: Double, y: Double): Int {
        val x0 = x.toInt(); val y0 = y.toInt()
        val x1 = min(x0 + 1, logo.width - 1); val y1 = min(y0 + 1, logo.height - 1)
        val fx = x - x0; val fy = y - y0
        fun px(ix: Int, iy: Int) = logo.argb[iy * logo.width + ix]
        fun ch(shift: Int): Int {
            val top = ((px(x0, y0) ushr shift) and 0xFF) * (1 - fx) + ((px(x1, y0) ushr shift) and 0xFF) * fx
            val bot = ((px(x0, y1) ushr shift) and 0xFF) * (1 - fx) + ((px(x1, y1) ushr shift) and 0xFF) * fx
            return (top * (1 - fy) + bot * fy).toInt().coerceIn(0, 255)
        }
        return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
