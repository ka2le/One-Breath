package dev.kalle.onebreath

import androidx.compose.foundation.Canvas
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.*

/** BLOCK is a tuft of grass, MEDITATE a single seed and SETTINGS a stemless dandelion head, all from the launcher art. */
enum class Mark { BLOCK, MEDITATE, HISTORY, PLAY, PAUSE, STOP, BELL, MUTE, SEARCH, CHECK, CLOSE, BACK, SETTINGS, SHIELD, ARROW, PREVIEW, INFO, REFRESH, REPEAT, ADD, DRAG, VIBRATION, LINK, PRESET, SAVE, LOAD, EDIT, DELETE, DOWN }

@Composable
fun BreathIcon(mark: Mark, description: String? = null, modifier: Modifier = Modifier, color: Color = Sage) {
    Canvas(modifier.size(24.dp).then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)) {
        val s = size.width / 24f
        fun line(a: Float, b: Float, c: Float, d: Float, w: Float = 1.6f) = drawLine(color, Offset(a*s,b*s),Offset(c*s,d*s),w*s,StrokeCap.Round)
        fun path(block: Path.() -> Unit) = drawPath(Path().apply(block),color,style=Stroke(1.6f*s,cap=StrokeCap.Round,join=StrokeJoin.Round))
        fun fill(block: Path.() -> Unit) = drawPath(Path().apply(block),color)
        when (mark) {
            Mark.DOWN -> { line(6f,9f,12f,15f); line(12f,15f,18f,9f) }
            Mark.EDIT -> {
                path { moveTo(4*s,16*s); lineTo(15*s,5*s); lineTo(19*s,9*s); lineTo(8*s,20*s); lineTo(3*s,21*s); close() }
                line(13f,7f,17f,11f)
            }
            Mark.DELETE -> {
                line(4f,6f,20f,6f); line(9f,3f,15f,3f)
                path { moveTo(6*s,6*s); lineTo(7*s,21*s); lineTo(17*s,21*s); lineTo(18*s,6*s) }
                line(10f,10f,10f,17f); line(14f,10f,14f,17f)
            }
            Mark.LOAD -> {
                path { moveTo(4*s,3*s); lineTo(15*s,3*s); lineTo(20*s,8*s); lineTo(20*s,21*s); lineTo(4*s,21*s); close() }
                path { moveTo(15*s,3*s); lineTo(15*s,8*s); lineTo(20*s,8*s) }
                line(12f,18f,12f,10f); line(8f,14f,12f,10f); line(12f,10f,16f,14f)
            }
            Mark.PRESET -> { path { moveTo(6*s,3*s); lineTo(18*s,3*s); lineTo(18*s,21*s); lineTo(12*s,17*s); lineTo(6*s,21*s); close() } }
            Mark.SAVE -> {
                path { moveTo(4*s,3*s); lineTo(15*s,3*s); lineTo(20*s,8*s); lineTo(20*s,21*s); lineTo(4*s,21*s); close() }
                path { moveTo(15*s,3*s); lineTo(15*s,8*s); lineTo(20*s,8*s) }
                line(12f,10f,12f,18f); line(8f,14f,12f,18f); line(12f,18f,16f,14f)
            }
            Mark.LINK -> {
                path { moveTo(10*s,8*s); lineTo(13*s,5*s); cubicTo(18*s,0*s,24*s,6*s,19*s,11*s); lineTo(16*s,14*s) }
                path { moveTo(14*s,16*s); lineTo(11*s,19*s); cubicTo(6*s,24*s,0*s,18*s,5*s,13*s); lineTo(8*s,10*s) }
                line(8f,16f,16f,8f)
            }
            Mark.DRAG -> { for(x in listOf(9f,15f)) for(y in listOf(6f,12f,18f)) drawCircle(color,1.2f*s,Offset(x*s,y*s)) }
            Mark.VIBRATION -> {
                drawRoundRect(color,Offset(8*s,5*s),Size(8*s,14*s),CornerRadius(2*s),style=Stroke(1.6f*s))
                path { moveTo(4*s,7*s); lineTo(2*s,10*s); lineTo(4*s,13*s); lineTo(2*s,16*s) }
                path { moveTo(20*s,7*s); lineTo(22*s,10*s); lineTo(20*s,13*s); lineTo(22*s,16*s) }
            }
            Mark.ADD -> { line(12f,5f,12f,19f); line(5f,12f,19f,12f) }
            Mark.HISTORY -> { line(5f,19f,5f,13f,2.5f); line(12f,19f,12f,5f,2.5f); line(19f,19f,19f,9f,2.5f) }
            Mark.BLOCK -> {
                fill { moveTo(9.2f*s,22*s); quadraticTo(9.6f*s,11*s,13.2f*s,2.5f*s); quadraticTo(12.6f*s,13*s,14.4f*s,22*s); close() }
                fill { moveTo(3.4f*s,22*s); quadraticTo(3.6f*s,14*s,1.2f*s,8.5f*s); quadraticTo(6.8f*s,13*s,8.2f*s,22*s); close() }
                fill { moveTo(15.4f*s,22*s); quadraticTo(18.6f*s,14.6f*s,22.8f*s,10.6f*s); quadraticTo(20.2f*s,16.6f*s,20*s,22*s); close() }
            }
            Mark.MEDITATE -> {
                line(6.5f,21f,14.5f,9.5f)
                for (k in -3..3) {
                    val a = atan2(-11.5f, 8f) + k * 0.38f
                    line(14.5f,9.5f,14.5f+cos(a)*7.2f*(1-abs(k)*0.08f),9.5f+sin(a)*7.2f*(1-abs(k)*0.08f),1.3f)
                }
                drawOval(color, Offset(4.9f*s,19.4f*s), Size(2.6f*s,3.4f*s))
            }
            Mark.PLAY -> drawPath(Path().apply { moveTo(8*s,4*s); lineTo(20*s,12*s); lineTo(8*s,20*s); close() },color)
            Mark.PAUSE -> { line(8f,5f,8f,19f); line(16f,5f,16f,19f) }
            Mark.STOP -> drawRoundRect(color, Offset(6*s,6*s),Size(12*s,12*s),CornerRadius(2*s))
            Mark.BELL, Mark.MUTE -> {
                path { moveTo(4*s,17*s); lineTo(6*s,14*s); lineTo(6*s,10*s); cubicTo(6*s,2*s,18*s,2*s,18*s,10*s); lineTo(18*s,14*s); lineTo(20*s,17*s); close() }
                line(10f,21f,14f,21f)
                if(mark == Mark.MUTE) line(3f,3f,21f,21f)
            }
            Mark.SEARCH -> { drawCircle(color,6.5f*s,Offset(10*s,10*s),style=Stroke(1.6f*s)); line(15f,15f,21f,21f) }
            Mark.CHECK -> { line(5f,12f,10f,17f); line(10f,17f,20f,6f) }
            Mark.CLOSE -> { line(6f,6f,18f,18f); line(18f,6f,6f,18f) }
            Mark.BACK -> { line(15f,5f,8f,12f); line(8f,12f,15f,19f) }
            Mark.ARROW -> { line(9f,6f,15f,12f); line(15f,12f,9f,18f) }
            Mark.SETTINGS -> {
                drawCircle(color,2.2f*s,Offset(12*s,12*s))
                for(i in 0 until 12) {
                    val a=i*PI/6
                    val ca=cos(a).toFloat(); val sa=sin(a).toFloat()
                    line(12+3.6f*ca,12+3.6f*sa,12+8.2f*ca,12+8.2f*sa,1.2f)
                    drawCircle(color,1.35f*s,Offset((12+9.6f*ca)*s,(12+9.6f*sa)*s))
                }
            }
            Mark.SHIELD -> { path { moveTo(12*s,2*s); lineTo(20*s,5*s); lineTo(20*s,12*s); quadraticTo(20*s,18*s,12*s,22*s); quadraticTo(4*s,18*s,4*s,12*s); lineTo(4*s,5*s); close() }; line(8f,12f,11f,15f); line(11f,15f,16f,9f) }
            Mark.PREVIEW -> { path { moveTo(2*s,12*s); quadraticTo(12*s,-1*s,22*s,12*s); quadraticTo(12*s,25*s,2*s,12*s) }; drawCircle(color,3*s,Offset(12*s,12*s),style=Stroke(1.6f*s)) }
            Mark.INFO -> { drawCircle(color,9*s,Offset(12*s,12*s),style=Stroke(1.6f*s)); line(12f,11f,12f,17f); drawCircle(color,0.9f*s,Offset(12*s,7*s)) }
            Mark.REFRESH -> { drawArc(color,30f,290f,false,Offset(4*s,4*s),Size(16*s,16*s),style=Stroke(1.6f*s)); line(20f,3f,20f,9f); line(20f,9f,14f,9f) }
            Mark.REPEAT -> {
                path { moveTo(8*s,5*s); lineTo(8*s,3*s); lineTo(21*s,3*s); lineTo(21*s,16*s); lineTo(19*s,16*s) }
                drawRoundRect(color,Offset(3*s,8*s),Size(13*s,13*s),CornerRadius(2*s),style=Stroke(1.6f*s))
            }
        }
    }
}

@Composable
fun IconAction(mark: Mark, description: String, modifier: Modifier = Modifier, color: Color = Quiet, onClick: () -> Unit) {
    IconButton(onClick=onClick, modifier=modifier.size(48.dp).semantics { contentDescription = description }) {
        BreathIcon(mark,color=color)
    }
}
