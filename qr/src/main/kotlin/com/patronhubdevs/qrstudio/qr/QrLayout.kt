package com.patronhubdevs.qrstudio.qr

/** Drawing primitives in module units; shared by the pixel renderer and the SVG exporter so both look identical. */
sealed interface Shape {
    val color: Int
    data class Rect(val x: Double, val y: Double, val w: Double, val h: Double, val radius: Double, override val color: Int) : Shape
    data class Circle(val cx: Double, val cy: Double, val r: Double, override val color: Int) : Shape
}

class LogoPlacement(val x: Double, val y: Double, val side: Double)

/** Shapes are painted in order (painter's algorithm). */
class QrLayout(val totalModules: Int, val shapes: List<Shape>, val logo: LogoPlacement?, val logoAreaFraction: Double)

object QrLayoutBuilder {
    private const val FINDER = 7
    private const val LOGO_PADDING_MODULES = 0.6

    fun build(matrix: QrMatrix, style: QrStyle): QrLayout {
        val n = matrix.size
        val q = style.quietZoneModules.coerceIn(0, 16)
        val total = n + 2 * q
        val fg = style.foreground
        val bg = style.background
        val shapes = ArrayList<Shape>(n * n / 2 + 16)
        shapes += Shape.Rect(0.0, 0.0, total.toDouble(), total.toDouble(), 0.0, bg)

        fun inFinder(x: Int, y: Int) =
            (x < FINDER && y < FINDER) || (x >= n - FINDER && y < FINDER) || (x < FINDER && y >= n - FINDER)

        for (y in 0 until n) for (x in 0 until n) {
            if (!matrix[x, y] || inFinder(x, y)) continue
            val px = (x + q).toDouble(); val py = (y + q).toDouble()
            shapes += when (style.dots) {
                DotStyle.SQUARE -> Shape.Rect(px, py, 1.0, 1.0, 0.0, fg)
                DotStyle.ROUNDED -> Shape.Rect(px, py, 1.0, 1.0, 0.3, fg)
                DotStyle.DOTS -> Shape.Circle(px + 0.5, py + 0.5, 0.46, fg)
            }
        }

        val (rOuter, rMid, rInner) = when (style.corners) {
            CornerStyle.SQUARE -> Triple(0.0, 0.0, 0.0)
            CornerStyle.ROUNDED -> Triple(2.0, 1.4, 0.9)
            CornerStyle.CIRCLE -> Triple(3.5, 2.5, 1.5)
        }
        for ((fx, fy) in listOf(0 to 0, n - FINDER to 0, 0 to n - FINDER)) {
            val ox = (fx + q).toDouble(); val oy = (fy + q).toDouble()
            shapes += Shape.Rect(ox, oy, 7.0, 7.0, rOuter, fg)
            shapes += Shape.Rect(ox + 1, oy + 1, 5.0, 5.0, rMid, bg)
            shapes += Shape.Rect(ox + 2, oy + 2, 3.0, 3.0, rInner, fg)
        }

        var placement: LogoPlacement? = null
        var areaFraction = 0.0
        style.logo?.let { logo ->
            val side = (logo.sizeFraction.coerceIn(0.0, 0.5) * n)
            if (side > 0.0) {
                val clear = side + 2 * LOGO_PADDING_MODULES
                val cx = total / 2.0
                val cy = total / 2.0
                shapes += Shape.Rect(cx - clear / 2, cy - clear / 2, clear, clear, 0.5, bg)
                placement = LogoPlacement(cx - side / 2, cy - side / 2, side)
                areaFraction = (clear * clear) / (n.toDouble() * n)
            }
        }
        return QrLayout(total, shapes, placement, areaFraction)
    }
}
