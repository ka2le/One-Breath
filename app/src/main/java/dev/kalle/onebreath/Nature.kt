package dev.kalle.onebreath

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.*

/*
 * Shapes from the launcher art (design/icon-exploration). Grass coordinates are in the art's 512 × 512 space:
 * each blade is a cubic centre line with a tapering width, split down the middle, and the shaded half
 * fades out towards the base. Used by Compose (this file) and by the native pause view.
 */
internal class BladeSpec(val p: FloatArray, val width: Float, val tone: Int, val side: Int)

/** The "Dense" tuft, back to front. Tones: 0 dark, 1 mid, 2 light, 3 centre. */
internal val denseGrass = listOf(
    BladeSpec(floatArrayOf(110f, 540f, 100f, 420f, 140f, 330f, 70f, 270f), 56f, 0, 1),
    BladeSpec(floatArrayOf(190f, 540f, 200f, 400f, 300f, 330f, 380f, 260f), 60f, 1, -1),
    BladeSpec(floatArrayOf(250f, 540f, 250f, 380f, 330f, 240f, 430f, 230f), 66f, 2, -1),
    BladeSpec(floatArrayOf(330f, 540f, 330f, 430f, 380f, 380f, 460f, 360f), 52f, 0, -1),
    BladeSpec(floatArrayOf(160f, 540f, 160f, 400f, 210f, 270f, 300f, 180f), 64f, 3, -1),
    BladeSpec(floatArrayOf(300f, 560f, 300f, 470f, 330f, 430f, 400f, 420f), 46f, 1, -1),
    BladeSpec(floatArrayOf(70f, 560f, 70f, 460f, 40f, 400f, 10f, 360f), 50f, 1, 1),
    BladeSpec(floatArrayOf(400f, 560f, 404f, 470f, 440f, 430f, 500f, 420f), 44f, 3, -1),
    BladeSpec(floatArrayOf(226f, 560f, 230f, 440f, 190f, 330f, 150f, 300f), 52f, 2, 1),
)

/** Outline of one blade: [full] is the whole blade, [half] the side that gets the fading shade. */
internal class BladeShape(val full: FloatArray, val half: FloatArray, val start: FloatArray, val end: FloatArray)

internal fun bladeShape(spec: BladeSpec, mirror: Boolean = false, sway: Float = 0f, n: Int = 28): BladeShape {
    val p = spec.p.copyOf()
    if (mirror) for (i in 0 until 8 step 2) p[i] = 512f - p[i]
    p[4] += sway * 0.5f; p[6] += sway
    val side = if (mirror) -spec.side else spec.side
    val cx = FloatArray(n + 1); val cy = FloatArray(n + 1); val nx = FloatArray(n + 1); val ny = FloatArray(n + 1); val h = FloatArray(n + 1)
    for (i in 0..n) {
        val t = i.toFloat() / n; val u = 1f - t
        cx[i] = u * u * u * p[0] + 3 * u * u * t * p[2] + 3 * u * t * t * p[4] + t * t * t * p[6]
        cy[i] = u * u * u * p[1] + 3 * u * u * t * p[3] + 3 * u * t * t * p[5] + t * t * t * p[7]
        val dx = 3 * u * u * (p[2] - p[0]) + 6 * u * t * (p[4] - p[2]) + 3 * t * t * (p[6] - p[4])
        val dy = 3 * u * u * (p[3] - p[1]) + 6 * u * t * (p[5] - p[3]) + 3 * t * t * (p[7] - p[5])
        val len = hypot(dx, dy).coerceAtLeast(0.001f)
        nx[i] = -dy / len; ny[i] = dx / len
        h[i] = spec.width / 2f * (1f - t).pow(0.85f)
    }
    val full = FloatArray(4 * (n + 1)); val half = FloatArray(4 * (n + 1))
    for (i in 0..n) {
        full[2 * i] = cx[i] + nx[i] * h[i]; full[2 * i + 1] = cy[i] + ny[i] * h[i]
        half[2 * i] = cx[i]; half[2 * i + 1] = cy[i]
        val j = 2 * (2 * n + 1 - i)
        full[j] = cx[i] - nx[i] * h[i]; full[j + 1] = cy[i] - ny[i] * h[i]
        half[j] = cx[i] + nx[i] * h[i] * side; half[j + 1] = cy[i] + ny[i] * h[i] * side
    }
    return BladeShape(full, half, floatArrayOf(p[0], p[1]), floatArrayOf(p[6], p[7]))
}

/** Grass tones for the dark UI. */
val GrassSage = listOf(Color(0xFF3E5A47), Color(0xFF4C6B55), Color(0xFF5E7F66), Color(0xFF56775E))
val GrassQuiet = listOf(Color(0xFF233330), Color(0xFF2A3C36), Color(0xFF33473F), Color(0xFF2E423A))
val GrassBright = listOf(Color(0xFF6E9C72), Color(0xFF8DB591), Color(0xFFB9CDB6), Color(0xFFA3C2A2))
val Seed = Color(0xFFE5EBE7)
val Sky = Color(0xFFA8DDF5)

private fun Color.darken(k: Float) = Color(red * k, green * k, blue * k, alpha)

private fun polyPath(points: FloatArray, origin: Offset, scale: Float) = Path().apply {
    moveTo(origin.x + points[0] * scale, origin.y + points[1] * scale)
    for (i in 2 until points.size step 2) lineTo(origin.x + points[i] * scale, origin.y + points[i + 1] * scale)
    close()
}

/** Draws the Dense tuft with its 512-space origin at [origin]. [phase] gently sways each blade. */
internal fun DrawScope.drawGrass(tones: List<Color>, origin: Offset, scale: Float, mirror: Boolean = false,
    sway: Float = 0f, phase: Float = 0f, blades: List<BladeSpec> = denseGrass) {
    blades.forEachIndexed { index, spec ->
        val shape = bladeShape(spec, mirror, sway * sin(phase + index * 1.3f))
        val color = tones[spec.tone]
        val dark = color.darken(0.72f)
        drawPath(polyPath(shape.full, origin, scale), color)
        drawPath(polyPath(shape.half, origin, scale), Brush.linearGradient(
            0.25f to dark.copy(alpha = 0f), 0.8f to dark,
            start = Offset(origin.x + shape.start[0] * scale, origin.y + shape.start[1] * scale),
            end = Offset(origin.x + shape.end[0] * scale, origin.y + shape.end[1] * scale)))
    }
}

/** A band of grass along the bottom of [modifier]'s area, tiled and mirrored to fill any width. */
@Composable
fun GrassStrip(modifier: Modifier, tones: List<Color> = GrassSage, moving: Boolean = false) {
    val transition = rememberInfiniteTransition(label = "grass")
    val wave by transition.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(7000, easing = LinearEasing)), label = "sway")
    Canvas(modifier) {
        val scale = size.height / 370f
        val step = 400f * scale
        clipRect {
            var x = -70f * scale; var k = 0
            while (x < size.width) {
                drawGrass(tones, Offset(x, size.height - 540f * scale + 8f * scale), scale, mirror = k % 2 == 1,
                    sway = if (moving) 9f else 0f, phase = if (moving) wave + k else 0f)
                x += step; k++
            }
        }
    }
}

/** One dandelion seed: [angle] in degrees, 0 = up, clockwise. */
internal fun DrawScope.drawSeed(body: Offset, angle: Float, length: Float, fan: Float, color: Color, stroke: Float) {
    val a = Math.toRadians(angle - 90.0)
    val tip = Offset(body.x + cos(a).toFloat() * length, body.y + sin(a).toFloat() * length)
    drawLine(color, body, tip, stroke, StrokeCap.Round)
    for (k in -3..3) {
        val b = Math.toRadians(angle + k * 22.0 - 90.0)
        val l = fan * (1f - abs(k) * 0.08f)
        drawLine(color, tip, Offset(tip.x + cos(b).toFloat() * l, tip.y + sin(b).toFloat() * l), stroke * 0.8f, StrokeCap.Round)
    }
    rotate(angle, body) { drawOval(color, Offset(body.x - stroke * 1.1f, body.y - stroke * 2f), androidx.compose.ui.geometry.Size(stroke * 2.2f, stroke * 4f)) }
}
