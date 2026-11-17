package com.patronhubdevs.qrstudio.feature.scan

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.runtime.State
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * Dimmed scrim with a rounded cut-out, corner brackets and an animated scan line.
 * Purely decorative (hidden from accessibility); the line stops when the system "remove animations" setting is on or scanning is paused.
 */
@Composable
fun ViewfinderOverlay(active: Boolean, animate: Boolean, modifier: Modifier = Modifier) {
    val line: State<Float> = if (animate && active) {
        rememberInfiniteTransition(label = "scanline").animateFloat(
            initialValue = 0.05f, targetValue = 0.95f,
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse), label = "line",
        )
    } else remember { mutableStateOf(0.5f) }
    val bracketColor = if (active) Color.White else Color.White.copy(alpha = 0.5f)

    Canvas(modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).clearAndSetSemantics { }) {
        val side = min(size.width, size.height) * 0.68f
        val left = (size.width - side) / 2f
        val top = (size.height - side) / 2f - size.height * 0.04f
        drawRect(Color.Black.copy(alpha = 0.55f))
        drawRoundRect(Color.Transparent, Offset(left, top), Size(side, side), CornerRadius(28.dp.toPx()), blendMode = BlendMode.Clear)

        val len = side * 0.18f
        val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun bracket(cx: Float, cy: Float, dx: Float, dy: Float) {
            val path = Path().apply { moveTo(cx, cy + dy * len); lineTo(cx, cy); lineTo(cx + dx * len, cy) }
            drawPath(path, bracketColor, style = stroke)
        }
        bracket(left, top, 1f, 1f); bracket(left + side, top, -1f, 1f)
        bracket(left, top + side, 1f, -1f); bracket(left + side, top + side, -1f, -1f)

        if (active) {
            val y = top + side * line.value
            drawLine(Color.White.copy(alpha = 0.85f), Offset(left + 16.dp.toPx(), y), Offset(left + side - 16.dp.toPx(), y), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

