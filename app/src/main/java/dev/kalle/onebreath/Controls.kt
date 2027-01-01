// @purpose Shared choice rows, wheel bands, seed-head switches and the chime slider
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.onebreath

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** A recess for controls that sit on a sheet, which already uses [Panel]. */
internal val Well = Ink.copy(alpha = .42f)

/** One short row of alternatives. No segment is lit while the setup uses a value outside the row. */
@Composable
internal fun Segments(modifier: Modifier = Modifier, color: Color = Panel, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(color), content = content)
}

/** The whole cell is the target; only its inset face is tinted. */
@Composable
internal fun RowScope.Segment(label: String, selected: Boolean, modifier: Modifier = Modifier, weight: Float = 1f,
    enabled: Boolean = true, role: Role = Role.Checkbox, fontSize: TextUnit = 15.sp, onClick: () -> Unit) {
    val lit = selected && enabled
    val shade by animateFloatAsState(if (lit) 1f else 0f, tween(180), label = "segment")
    Box(modifier.weight(weight).heightIn(min = 48.dp).clip(RoundedCornerShape(20.dp))
        .selectable(selected, enabled = enabled, role = role, onClick = onClick)
        .padding(4.dp).clip(RoundedCornerShape(16.dp)).background(Sage.copy(alpha = .15f * shade))
        .padding(horizontal = 4.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
        Text(label, fontSize = fontSize, lineHeight = fontSize * 1.25f, maxLines = 2, textAlign = TextAlign.Center,
            color = if (lit) Sage else if (enabled) Quiet else Quiet.copy(alpha = .6f),
            fontWeight = if (lit) FontWeight.Medium else FontWeight.Normal)
    }
}

/** The centre line of every snapping wheel. */
@Composable
internal fun WheelBand(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(16.dp)).background(Sage.copy(alpha = .09f)))
}

/** Keeps the number in the middle of its band and the unit at the trailing edge, unless large text needs the room. */
@Composable
internal fun WheelWithUnit(unit: String, height: Dp, modifier: Modifier = Modifier, wheel: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(modifier.height(height), contentAlignment = Alignment.Center) {
        val digits = with(LocalDensity.current) { 36.sp.toDp() * 2.2f }
        val centred = maxWidth >= digits + 96.dp
        WheelBand()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (centred) Spacer(Modifier.width(48.dp))
            wheel(Modifier.weight(1f))
            Text(unit, Modifier.width(48.dp), fontSize = 15.sp, color = Quiet)
        }
    }
}

/** The dandelion head from Settings and the timer, reduced to a handle for switches and sliders. */
internal fun DrawScope.drawSeedHead(center: Offset, radius: Float, fill: Color, mark: Color) {
    drawCircle(fill, radius, center)
    for (i in 0 until 8) {
        val a = i * PI / 4
        val ray = Offset(cos(a).toFloat(), sin(a).toFloat())
        drawLine(mark, center + ray * (radius * .28f), center + ray * (radius * .6f), radius * .1f, StrokeCap.Round)
    }
    drawCircle(mark, radius * .14f, center)
}

/** A custom switch: the thumb is a small seed head that moves into a sage track. */
@Composable
fun GrassSwitch(on: Boolean, modifier: Modifier = Modifier) {
    val position by animateFloatAsState(if (on) 1f else 0f, tween(220), label = "switch")
    Canvas(modifier.size(width = 54.dp, height = 32.dp)) {
        val r = size.height / 2
        drawRoundRect(lerp(Line, Sage, position), cornerRadius = CornerRadius(r, r))
        if (position < 1f) {
            val edge = 1.dp.toPx()
            drawRoundRect(Quiet.copy(alpha = .55f * (1f - position)), Offset(edge / 2, edge / 2),
                Size(size.width - edge, size.height - edge), CornerRadius(r - edge / 2, r - edge / 2), style = Stroke(edge))
        }
        drawSeedHead(Offset(r + (size.width - 2 * r) * position, r), r - 4.dp.toPx(),
            lerp(Quiet, Ink, position), lerp(Ink, Sage, position))
    }
}

/** Without [onCheckedChange] the surrounding row owns the switch semantics and target. */
@Composable
internal fun SettingsSwitch(checked: Boolean, modifier: Modifier = Modifier, onCheckedChange: ((Boolean) -> Unit)? = null) {
    val target = if (onCheckedChange == null) Modifier else Modifier.clip(RoundedCornerShape(24.dp))
        .toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange)
        .sizeIn(minWidth = 54.dp, minHeight = 48.dp)
    Box(modifier.then(target), contentAlignment = Alignment.Center) { GrassSwitch(checked) }
}

/** A slider over list positions. Material keeps the gestures and focus; the stem, stops and seed head are ours. */
@Composable
internal fun SeedSlider(index: Int, last: Int, enabled: Boolean, color: Color, modifier: Modifier = Modifier, onIndex: (Int) -> Unit) {
    val tint = if (enabled) color else lerp(Panel, color, .45f)
    Slider(value = index.toFloat(), onValueChange = { onIndex(it.roundToInt().coerceIn(0, last)) },
        modifier = modifier, enabled = enabled, steps = (last - 1).coerceAtLeast(0), valueRange = 0f..last.toFloat(),
        thumb = {
            Canvas(Modifier.size(26.dp)) { drawSeedHead(center, 11.dp.toPx(), tint, Panel) }
        },
        track = {
            // The slider insets this track by half a thumb, so its ends are the first and last thumb centres.
            Canvas(Modifier.fillMaxWidth().height(26.dp)) {
                val y = size.height / 2
                val reached = size.width * index / last
                drawLine(Line, Offset(0f, y), Offset(size.width, y), 3.dp.toPx(), StrokeCap.Round)
                for (stop in index + 1..last) {
                    drawCircle(Quiet.copy(alpha = if (enabled) .7f else .35f), 1.25.dp.toPx(), Offset(size.width * stop / last, y))
                }
                if (index > 0) drawLine(tint, Offset(0f, y), Offset(reached, y), 3.dp.toPx(), StrokeCap.Round)
            }
        })
}
