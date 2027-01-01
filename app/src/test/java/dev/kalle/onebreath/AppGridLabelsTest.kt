package dev.kalle.onebreath

import org.junit.Assert.assertEquals
import org.junit.Test

class AppGridLabelsTest {
    private val base = "Daily News"
    private val digest = "Daily News Digest"
    private val weekend = "Daily News Weekend Edition"
    private val names = listOf(base, digest, weekend)

    // The UI supplies measured glyphs. Here a fixed cell keeps the collision deterministic.
    private fun display(label: String, width: Int, peers: List<String> = names) =
        distinguishAppLabel(label, peers) { if (it.length <= width) null else it.take(width - 1) }

    @Test fun onlyCollidingTruncationsChange() {
        assertEquals(base, display(base, 11))
        assertEquals("…Digest", display(digest, 11))
        assertEquals("…Weekend", display(weekend, 11))
        assertEquals(weekend, display(weekend, 11, listOf(weekend)))
        assertEquals(weekend, display(weekend, 14))
        assertEquals(digest, display(digest, 30))
    }

    @Test fun narrowedCellsKeepTheBaseAndExposeTheDistinction() {
        assertEquals(base, display(base, 8))
        assertEquals("…Digest", display(digest, 8))
        assertEquals("…Weekend", display(weekend, 8, listOf(base, weekend)))
        assertEquals("Weekend", display(weekend, 7))
        assertEquals("…Digest", display(digest, 8, listOf(base, digest)))
        assertEquals(weekend, display(weekend, 8, listOf(weekend, weekend)))
    }

    @Test fun nestedBaseNamesStillDistinguishTheMiddleLabel() {
        val extended = "$digest Plus"
        val labels = listOf(base, digest, extended)
        assertEquals(base, display(base, 8, labels))
        assertEquals("…Digest", display(digest, 8, labels))
        assertEquals("…Plus", display(extended, 8, labels))
    }

    @Test fun longSingleWordsKeepTheDistinctEnding() {
        val labels = listOf("DailyNewsAlpha", "DailyNewsBeta")
        assertEquals("…Alpha", display(labels[0], 8, labels))
        assertEquals("…Beta", display(labels[1], 8, labels))
    }
}
