package dev.kalle.onebreath

import kotlin.math.abs

/** Rounded steps close to 5% of a session, always within its 1–99% interval bounds. */
fun chimeIntervals(minutes: Int): List<Int> {
    val total=minutes.coerceIn(1,180)*60
    val step=listOf(5,10,15,30,60,120,180,300,600,900,1800)
        .minBy { abs(it-total/20.0) }
    return listOf(0)+(step..(total*99/100) step step).filter { it*100>=total }
}

fun snapChime(seconds: Int, minutes: Int): Int {
    if(seconds<=0) return 0
    return chimeIntervals(minutes).drop(1).minBy { abs(it.toLong()-seconds) }
}

fun defaultChime(minutes: Int)=snapChime(minutes.coerceIn(1,180)*60/5,minutes)

fun resizeChime(seconds: Int,oldMinutes: Int,newMinutes: Int)=
    if(seconds==defaultChime(oldMinutes)) defaultChime(newMinutes) else snapChime(seconds,newMinutes)

fun chimeLabel(seconds: Int): String = when {
    seconds<=0 -> uiText("Off", "Av")
    seconds<60 -> "${seconds}s"
    seconds%60==0 -> "${seconds/60}m"
    else -> "${seconds/60}m ${seconds%60}s"
}
