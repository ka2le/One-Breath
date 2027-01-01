package dev.kalle.onebreath

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryChartTapTest {
    @Test fun enlargedLastDateOwnsBothDigitsButNotTheAdjacentBar() {
        // 320 dp at 2x density, 150% text. The plot spans screen x=72..568.
        fun tap(x: Float, onAxis: Boolean) = historyChartTap(x - 72f, 496f, 30) { i ->
            if (onAxis && i == 29) 44 else 0
        }
        assertEquals(29, tap(546f, true))
        assertEquals(29, tap(577f, true))
        assertEquals(28, tap(546f, false))
        assertEquals(29, tap(560f, false))
        assertNull(tap(577f, false))
        assertNull(tap(590f, true))
    }

    @Test fun allPrintedDaysAndPlotColumnsStaySelectableAtBothWidths() {
        for (width in listOf(496f, 544f)) {
            for (count in listOf(7, 30)) {
                for (i in 0 until count) {
                    val x = (i + .5f) * width / count
                    assertEquals(i, historyChartTap(x, width, count) { 0 })
                    if ((count - 1 - i) % 7 == 0) {
                        for (label in listOf(28, 36, 44)) {
                            for (offset in listOf(1 - label / 2, 0, label / 2 - 1)) {
                                assertEquals(i, historyChartTap(x + offset, width, count) { day ->
                                    if ((count - 1 - day) % 7 == 0) label else 0
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}
