package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class LinkedAppsTest {
    @Test fun independentAppsKeepTheirOwnRulesAndCounts() {
        val links = LinkedApps()
        assertEquals(setOf("a"), links.members("a"))
        assertEquals("a", links.key("a"))
        assertEquals(2, links.usage("a", DailyOpens("today", mapOf("a" to 2, "b" to 4)), 5).opens)
    }

    @Test fun linkingTwoGroupsIsTransitiveAndKeepsOtherGroups() {
        val linked = LinkedApps().link("b", "a").link("c", "d").link("x", "y").link("b", "d")
        for (pkg in listOf("a", "b", "c", "d")) {
            assertEquals(setOf("a", "b", "c", "d"), linked.members(pkg))
            assertEquals("a", linked.key(pkg))
        }
        assertEquals(setOf("x", "y"), linked.members("x"))
        assertEquals(2, linked.groups.size)
    }

    @Test fun repeatedLinkOrSelfLinkNeverDuplicatesCounts() {
        val linked = LinkedApps().link("a", "a").link("a", "b").link("b", "a")
        assertEquals(1, linked.groups.size)
        assertEquals(6, linked.usage("b", DailyOpens("today", mapOf("a" to 2, "b" to 4)), 5).opens)
    }

    @Test fun sharedCountReachesAndExceedsSameAllowanceFromEitherApp() {
        val linked = LinkedApps().link("a", "b")
        var daily = DailyOpens("today")
        daily = daily.record("a", "today").record("b", "today")
        assertTrue(linked.usage("a", daily, 2).reached)
        assertFalse(linked.usage("b", daily, 2).exceeded)
        daily = daily.record("b", "today")
        assertEquals(linked.usage("a", daily, 2), linked.usage("b", daily, 2))
        assertTrue(linked.usage("a", daily, 2).exceeded)
    }

    @Test fun usageResetAtMidnightKeepsMembership() {
        val linked = LinkedApps().link("a", "b")
        val daily = DailyOpens("yesterday", mapOf("a" to 3, "b" to 4)).record("b", "today")
        assertEquals(1, linked.usage("a", daily, 5).opens)
        assertEquals(2, linked.members("b").size)
    }

    @Test fun unlinkRetainsOnlyEachAppsOwnDailyContribution() {
        val linked = LinkedApps().link("a", "b").link("a", "c").unlink("a")
        val daily = DailyOpens("today", mapOf("a" to 2, "b" to 3, "c" to 4))
        assertEquals("b", linked.key("c"))
        assertEquals(7, linked.usage("b", daily, 5).opens)
        assertEquals(2, linked.usage("a", daily, 5).opens)
        assertEquals(9, daily.counts.values.sum())
    }

    @Test fun unlinkPairRestoresIndependentApps() {
        val linked = LinkedApps().link("a", "b").unlink("b")
        assertTrue(linked.groups.isEmpty())
        assertEquals(setOf("a"), linked.members("a"))
        assertEquals(setOf("b"), linked.members("b"))
    }

    @Test fun sharedCountersSaturateWithoutOverflow() {
        assertEquals(Int.MAX_VALUE, LinkedApps().link("a", "b").usage("a",
            DailyOpens("today", mapOf("a" to Int.MAX_VALUE, "b" to 1)), 5).opens)
    }

    @Test fun mergedRepeatBucketsKeepEarliestStartAndCombinedCount() {
        val merged = mergeRepeatWindows(listOf(RepeatOpenWindow(100, 2, 1), RepeatOpenWindow(400, 3, 1)), 500, 10, 1)!!
        assertEquals(100L, merged.start)
        assertEquals(5, merged.count)
        assertFalse(merged.shouldPause(500, 5, 10, 1))
        assertTrue(merged.record(600, 10, 1).shouldPause(600, 5, 10, 1))
        assertEquals(0L, merged.remaining(600100, 10, 1))
    }

    @Test fun mergeDiscardsExpiredWrongBootAndRollbackBuckets() {
        assertNull(mergeRepeatWindows(listOf(RepeatOpenWindow(100, 4, 1), RepeatOpenWindow(600200, 4, 2),
            RepeatOpenWindow(900000, 4, 1)), 600200, 10, 1))
    }

    @Test fun repeatIgnoreSurvivesMergeAndNeverExtendsWindow() {
        val merged = mergeRepeatWindows(listOf(RepeatOpenWindow(100, 6, 1, true), RepeatOpenWindow(1000, 2, 1)), 1500, 10, 1)!!
        assertTrue(merged.ignored)
        assertEquals(8, merged.count)
        assertFalse(merged.record(2000, 10, 1).shouldPause(2000, 5, 10, 1))
        assertEquals(600100L, merged.start + 600000)
        assertFalse(merged.record(600100, 10, 1).ignored)
    }

    @Test fun mergedRepeatCountersSaturate() {
        assertEquals(Int.MAX_VALUE, mergeRepeatWindows(listOf(RepeatOpenWindow(100, Int.MAX_VALUE, 1),
            RepeatOpenWindow(100, 1, 1)), 500, 10, 1)!!.count)
    }
}
