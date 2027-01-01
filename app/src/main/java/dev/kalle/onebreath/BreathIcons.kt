package dev.kalle.onebreath

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/** BLOCK is a tuft of grass, MEDITATE a single seed and SETTINGS a stemless dandelion head, all from the launcher art. */
enum class Mark { BLOCK, MEDITATE, HISTORY, PLAY, PAUSE, STOP, BELL, MUTE, SEARCH, CHECK, CLOSE, BACK, SETTINGS, SHIELD, ARROW, PREVIEW, INFO, REFRESH, REPEAT, ADD, MINUS, UNLOCKED, DRAG, VIBRATION, LINK, PRESET, DOWNLOAD, EDIT, DELETE, DOWN }

/**
 * One layer of an icon on the shared 24-unit grid. Every mark is centred on 12,12 inside a 2–22 live area, uses the
 * same round 1.6 pen, and gets a pale wash inside closed shapes. A zero width fills the path.
 */
private class Layer(width: Float, val alpha: Float, build: () -> Path) {
    val path by lazy(LazyThreadSafetyMode.NONE, build)
    val style: DrawStyle = if (width == 0f) Fill else Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
}

private fun svg(data: String): () -> Path = { PathParser().parsePathString(data).toPath() }
private fun line(data: String, width: Float = 1.6f) = Layer(width, 1f, svg(data))
private fun faint(data: String, width: Float = 1.3f) = Layer(width, .55f, svg(data))
private fun solid(data: String, alpha: Float = 1f) = Layer(0f, alpha, svg(data))
private fun outlined(data: String, width: Float = 1.6f) = listOf(solid(data, .16f), line(data, width))
private fun circle(x: Float, y: Float, r: Float) = "M${x - r} $y a$r $r 0 1 0 ${2 * r} 0 a$r $r 0 1 0 ${-2 * r} 0 Z"

private const val BELL = "M12 4 C8.6 4 6.6 6.5 6.6 9.7 C6.6 13.2 5.7 14.7 4.7 16 C4.4 16.45 4.7 17 5.2 17 L18.8 17 " +
    "C19.3 17 19.6 16.45 19.3 16 C18.3 14.7 17.4 13.2 17.4 9.7 C17.4 6.5 15.4 4 12 4 Z"
private const val BELL_FITTINGS = "M12 2.75 L12 4 M9.9 19.6 C10.4 20.5 11.1 21 12 21 C12.9 21 13.6 20.5 14.1 19.6"

private val artwork: Map<Mark, List<Layer>> = Mark.entries.associateWith(::layers)

private fun layers(mark: Mark): List<Layer> = when (mark) {
    Mark.DOWN -> listOf(line("M6.5 9.25 L12 14.75 L17.5 9.25"))
    Mark.BACK -> listOf(line("M14.75 6.5 L9.25 12 L14.75 17.5"))
    Mark.ARROW -> listOf(line("M9.25 6.5 L14.75 12 L9.25 17.5"))
    Mark.CHECK -> listOf(line("M5 12.5 L9.75 17.25 L19 6.75", 1.8f))
    Mark.CLOSE -> listOf(line("M7 7 L17 17 M17 7 L7 17"))
    Mark.ADD -> listOf(line("M12 5.5 L12 18.5 M5.5 12 L18.5 12"))
    Mark.MINUS -> listOf(line("M5.5 12 L18.5 12"))
    Mark.PLAY -> listOf(solid("M9.93 6.15 L17.87 11.05 Q19.4 12 17.87 12.95 L9.93 17.85 Q8.4 18.8 8.4 17 L8.4 7 Q8.4 5.2 9.93 6.15 Z"))
    Mark.PAUSE -> listOf(line("M8.75 6.5 L8.75 17.5 M15.25 6.5 L15.25 17.5", 2.8f))
    Mark.STOP -> listOf(solid("M9 6.5 L15 6.5 Q17.5 6.5 17.5 9 L17.5 15 Q17.5 17.5 15 17.5 L9 17.5 Q6.5 17.5 6.5 15 L6.5 9 Q6.5 6.5 9 6.5 Z"))
    Mark.REFRESH -> listOf(line("M5.32 8.85 A7.5 7.5 0 1 1 5.71 16.33 M5.1 4.75 L5.1 9 L9.35 9"))
    Mark.SEARCH -> outlined(circle(10.75f, 10.75f, 6.25f)) +
        line("M15.2 15.2 L20 20", 1.8f) + faint("M7.6 10.75 C7.6 9 9 7.6 10.75 7.6")
    Mark.INFO -> outlined(circle(12f, 12f, 8.5f)) + line("M12 11.5 L12 16") + solid(circle(12f, 8.2f, 1.05f))
    Mark.BELL -> outlined(BELL) + line(BELL_FITTINGS) + faint("M9.2 9.6 C9.3 8.1 10 7 11.3 6.6")
    // The bell recedes so the stroke stays clear at every size.
    Mark.MUTE -> listOf(faint(BELL, 1.5f), faint(BELL_FITTINGS, 1.5f), line("M4.5 4.5 L19.5 19.5"))
    Mark.SHIELD -> outlined("M12 3.1 C13.9 4.5 16.3 5.4 19 5.6 L19 11.3 C19 15.9 16.2 19.2 12 20.9 C7.8 19.2 5 15.9 5 11.3 L5 5.6 C7.7 5.4 10.1 4.5 12 3.1 Z") +
        // A sprout, sheltered: blocking protects something rather than locking it away.
        line("M12 16.4 L12 11.5", 1.4f) +
        solid("M12 13.4 C9.9 13.4 8.5 12.2 8.3 10 C10.6 10 12 11.2 12 13.4 Z M12 11.8 C12 9.6 13.4 8.3 15.7 8.2 C15.7 10.5 14.2 11.8 12 11.8 Z")
    Mark.PREVIEW -> outlined("M2.75 12 C5 8 8.2 6 12 6 C15.8 6 19 8 21.25 12 C19 16 15.8 18 12 18 C8.2 18 5 16 2.75 12 Z") +
        line(circle(12f, 12f, 2.75f))
    Mark.UNLOCKED -> outlined("M8 10.75 L16 10.75 C17.4 10.75 18.5 11.85 18.5 13.25 L18.5 17.75 C18.5 19.15 17.4 20.25 16 20.25 L8 20.25 C6.6 20.25 5.5 19.15 5.5 17.75 L5.5 13.25 C5.5 11.85 6.6 10.75 8 10.75 Z", 1.9f) +
        line("M8.25 10.75 L8.25 7.5 C8.25 5.3 9.9 3.75 12 3.75 C13.8 3.75 15.2 4.8 15.6 6.4 M12 14.5 L12 16.5", 1.9f)
    Mark.LINK -> listOf(line("M10.75 8.25 L7.75 8.25 C5.68 8.25 4 9.93 4 12 C4 14.07 5.68 15.75 7.75 15.75 L10.75 15.75 " +
        "M13.25 8.25 L16.25 8.25 C18.32 8.25 20 9.93 20 12 C20 14.07 18.32 15.75 16.25 15.75 L13.25 15.75 M9 12 L15 12", 1.8f))
    Mark.REPEAT -> outlined("M6.5 8.75 L12.5 8.75 C14 8.75 15.25 10 15.25 11.5 L15.25 17.5 C15.25 19 14 20.25 12.5 20.25 L6.5 20.25 C5 20.25 3.75 19 3.75 17.5 L3.75 11.5 C3.75 10 5 8.75 6.5 8.75 Z", 1.8f) +
        line("M8.75 5.9 C8.75 4.7 9.7 3.75 10.9 3.75 L17.5 3.75 C19 3.75 20.25 5 20.25 6.5 L20.25 13.1 C20.25 14.3 19.3 15.25 18.1 15.25", 1.8f)
    Mark.DRAG -> listOf(solid(listOf(9f, 15f).flatMap { x -> listOf(6.5f, 12f, 17.5f).map { y -> circle(x, y, 1.35f) } }.joinToString(" ")))
    Mark.VIBRATION -> outlined("M10.5 4.75 L13.5 4.75 C14.6 4.75 15.5 5.65 15.5 6.75 L15.5 17.25 C15.5 18.35 14.6 19.25 13.5 19.25 L10.5 19.25 C9.4 19.25 8.5 18.35 8.5 17.25 L8.5 6.75 C8.5 5.65 9.4 4.75 10.5 4.75 Z") +
        line("M5.9 9 C5.2 11 5.2 13 5.9 15 M18.1 9 C18.8 11 18.8 13 18.1 15") +
        faint("M3.4 7.5 C2.2 10.4 2.2 13.6 3.4 16.5 M20.6 7.5 C21.8 10.4 21.8 13.6 20.6 16.5", 1.6f)
    Mark.PRESET -> outlined("M6.5 6 C6.5 4.9 7.4 4 8.5 4 L15.5 4 C16.6 4 17.5 4.9 17.5 6 L17.5 19.4 C17.5 20.1 16.7 20.5 16.2 20 L12 16.4 L7.8 20 C7.3 20.5 6.5 20.1 6.5 19.4 Z") +
        line("M12 7.75 L12 12.25 M9.75 10 L14.25 10", 1.4f)
    Mark.DOWNLOAD -> listOf(line("M12 3.75 L12 14.5 M7.75 10.5 L12 14.75 L16.25 10.5 " +
        "M4.25 15.5 L4.25 17.25 C4.25 18.9 5.35 20.25 7 20.25 L17 20.25 C18.65 20.25 19.75 18.9 19.75 17.25 L19.75 15.5"))
    Mark.EDIT -> outlined("M4.25 19.75 L5.1 15.9 L15.9 5.1 C16.7 4.3 18 4.3 18.8 5.1 L18.9 5.2 C19.7 6 19.7 7.3 18.9 8.1 L8.1 18.9 Z") +
        line("M13.9 7.1 L16.9 10.1", 1.4f)
    Mark.DELETE -> outlined("M6.25 6.75 L7.05 18.2 C7.15 19.5 8 20.25 9.2 20.25 L14.8 20.25 C16 20.25 16.85 19.5 16.95 18.2 L17.75 6.75 Z") +
        line("M4.5 6.75 L19.5 6.75 M9.25 6.5 L9.25 5.75 C9.25 4.65 10 4 11 4 L13 4 C14 4 14.75 4.65 14.75 5.75 L14.75 6.5") +
        faint("M10.25 10.5 L10.5 16.5 M13.75 10.5 L13.5 16.5")
    Mark.HISTORY -> listOf(line("M6 18.4 L6 14.2 M12 18.4 L12 5.6 M18 18.4 L18 10", 3.2f))
    Mark.BLOCK -> listOf(
        solid("M8.9 20.5 C8.7 15.6 6.8 11.6 3 8.8 C4.4 12.6 4.9 16.4 4.9 20.5 Z M15.1 20.5 C15.4 16.4 17.3 12.8 21 10.2 C19.6 13.6 19.1 16.8 19.1 20.5 Z", .72f),
        solid("M9.7 20.5 C9.7 14 10.8 8 13.6 3 C13.2 8.5 13.6 14.5 14.3 20.5 Z"))
    Mark.MEDITATE -> listOf(
        Layer(1.4f, 1f) { Path().apply { seedStem() } },
        Layer(1.2f, 1f) { Path().apply { seedFilaments() } },
        Layer(0f, 1f) { Path().apply { seedPoints() } })
    Mark.SETTINGS -> listOf(
        Layer(1.3f, 1f) { Path().apply {
            for (i in 0 until 8) {
                val from = around(i * 45.0, 3.4f); val to = around(i * 45.0, 7.4f)
                moveTo(from.x, from.y); lineTo(to.x, to.y)
            }
        } },
        Layer(0f, 1f) { Path().apply {
            addOval(Rect(Offset(12f, 12f), 1.9f))
            for (i in 0 until 8) addOval(Rect(around(i * 45.0, 8.7f), 1.15f))
        } },
        // Seeds on the far side of the head sit between the near ones.
        Layer(0f, .6f) { Path().apply { for (i in 0 until 8) addOval(Rect(around(i * 45.0 + 22.5, 6.3f), .8f)) } })
}

private fun around(degrees: Double, radius: Float): Offset {
    val a = Math.toRadians(degrees)
    return Offset(12f + radius * sin(a).toFloat(), 12f - radius * cos(a).toFloat())
}

/** The seed is laid out upright, then leans into the wind around the middle of the grid. */
private fun leaning(x: Float, y: Float): Offset {
    val a = Math.toRadians(34.0)
    val c = cos(a).toFloat(); val s = sin(a).toFloat()
    val dx = x - 12f; val dy = y - 12f
    return Offset(11f + dx * c - dy * s, 12f + dx * s + dy * c)
}

private const val CROWN = 10.2f
private fun filament(k: Int): Pair<Double, Float> = Math.toRadians(k * 29.0) to 7.4f * (1f - .045f * k * k)
private fun filamentTip(k: Int): Offset {
    val (a, length) = filament(k)
    return leaning(12f + length * sin(a).toFloat(), CROWN - length * cos(a).toFloat())
}

private fun Path.seedStem() {
    val foot = leaning(12f, 18.4f); val bend = leaning(12.9f, 14.4f); val crown = leaning(12f, CROWN)
    moveTo(foot.x, foot.y); quadraticTo(bend.x, bend.y, crown.x, crown.y)
}

private fun Path.seedFilaments() {
    val crown = leaning(12f, CROWN)
    for (k in -2..2) {
        val (a, length) = filament(k)
        val bend = leaning(12f + length * .3f * sin(a).toFloat(), CROWN - length * (.62f * cos(a).toFloat() + .08f))
        val tip = filamentTip(k)
        moveTo(crown.x, crown.y); quadraticTo(bend.x, bend.y, tip.x, tip.y)
    }
}

private fun Path.seedPoints() {
    for (k in -2..2) addOval(Rect(filamentTip(k), .85f))
    val top = leaning(12f, 17.6f); val end = leaning(12f, 22f)
    val rightTop = leaning(13.7f, 19f); val rightEnd = leaning(13.3f, 21.3f)
    val leftTop = leaning(10.3f, 19f); val leftEnd = leaning(10.7f, 21.3f)
    moveTo(top.x, top.y)
    cubicTo(rightTop.x, rightTop.y, rightEnd.x, rightEnd.y, end.x, end.y)
    cubicTo(leftEnd.x, leftEnd.y, leftTop.x, leftTop.y, top.x, top.y)
    close()
}

@Composable
fun BreathIcon(mark: Mark, description: String? = null, modifier: Modifier = Modifier, color: Color = Sage) {
    Canvas(modifier.size(24.dp).then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)) {
        val unit = size.minDimension / 24f
        withTransform({
            translate((size.width - 24f * unit) / 2f, (size.height - 24f * unit) / 2f)
            scale(unit, unit, Offset.Zero)
        }) {
            artwork.getValue(mark).forEach { drawPath(it.path, color, alpha = it.alpha, style = it.style) }
        }
    }
}

@Composable
fun IconAction(mark: Mark, description: String, modifier: Modifier = Modifier, color: Color = Quiet, onClick: () -> Unit) {
    IconButton(onClick=onClick, modifier=modifier.size(48.dp).semantics { contentDescription = description }) {
        BreathIcon(mark,color=color)
    }
}
