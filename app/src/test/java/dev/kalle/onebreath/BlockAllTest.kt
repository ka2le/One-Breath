package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class BlockAllTest {
    @Test fun countsElapsedTimeAndExpiresExactly() {
        val block = BlockAllSession.start(2, 1000, 7)
        assertEquals(120_000L, block.remaining(1000, 7))
        assertEquals(1L, block.remaining(120_999, 7))
        assertEquals(0L, block.remaining(121_000, 7))
        assertEquals(0L, block.remaining(500_000, 7))
    }
    @Test fun restartRestoresDeadlineButRebootClearsIt() {
        val original = BlockAllSession.start(30, 42, 8)
        val restored = BlockAllSession(original.deadline, original.boot)
        assertEquals(1_799_000L, restored.remaining(1042, 8))
        assertEquals(0L, restored.remaining(100, 9))
    }
    @Test fun durationBoundsAndRounding() {
        assertEquals(60_000L, BlockAllSession.start(0, 0, 1).remaining(0, 1))
        assertEquals(10_800_000L, BlockAllSession.start(999, 0, 1).remaining(0, 1))
        assertEquals("30:00", blockAllTime(1_800_000))
        assertEquals("1:00", blockAllTime(59_001))
        assertEquals("0:01", blockAllTime(1))
        assertEquals("0:00", blockAllTime(-1))
    }
    private fun blocked(pkg: String, all: Boolean = true, enabled: Boolean = false) =
        blockedByRules(pkg, setOf("selected", "camera"), enabled, all, setOf("camera"), setOf("settings", "home", "own", "keyboard"))
    @Test fun allBlocksUnselectedAppsWithRegularToggleOff() {
        assertTrue(blocked("social"))
        assertTrue(blocked("selected"))
        assertTrue(blocked("non.launcher.app"))
    }
    @Test fun exceptionsOverrideRegularSelectionDuringAllBlock() {
        assertFalse(blocked("camera", enabled = true))
        assertTrue(blocked("camera", all = false, enabled = true))
    }
    @Test fun essentialSurfacesAlwaysStayUsable() {
        listOf("settings", "home", "own", "keyboard").forEach { assertFalse(blocked(it)) }
    }
    @Test fun afterExpiryOnlyRegularRulesApply() {
        assertFalse(blocked("social", all = false, enabled = true))
        assertTrue(blocked("selected", all = false, enabled = true))
        assertFalse(blocked("selected", all = false, enabled = false))
    }
    @Test fun suggestionsRecognizeSamsungGoogleAndBankingWithoutBroadSubstringMatches() {
        listOf("com.sec.android.app.popupcalculator", "com.samsung.android.calendar", "com.google.android.apps.maps",
            "com.sec.android.app.camera", "com.bankid.bus", "com.nordea.mobilebank").forEach {
            assertTrue(it, suggestBlockAllException(it, "Localised tool"))
        }
        assertTrue(suggestBlockAllException("other.bank", "Nordea Mobile"))
        assertTrue(suggestBlockAllException("other.tool", "Kalender"))
        assertFalse(suggestBlockAllException("social", "Camera Roll Social".replace("Camera", "Cameragram")))
        assertFalse(suggestBlockAllException("com.game.bank", "Bank Tycoon"))
        assertFalse(suggestBlockAllException("com.maps.game", "Mapstory"))
    }
    @Test fun allRuleChangeOverridesAnApprovedContinuousVisitAndUnlock() {
        val visits = UsageVisitTracker()
        visits.resumed("social", "Feed", setOf("social"), true, setOf("social"))
        assertNull(visits.pending)
        visits.recheck(setOf("social"), true, resetApproval = true)
        assertEquals("social", visits.pending)
    }
    @Test fun removingGlobalBlockReevaluatesCurrentAppWithoutNewResumeEvent() {
        val visits = UsageVisitTracker()
        visits.resumed("social", "Feed", setOf("social"), true)
        visits.recheck(emptySet(), true, resetApproval = true)
        assertNull(visits.pending)
        assertEquals("social", visits.foreground)
        visits.recheck(setOf("social"), true, resetApproval = true)
        assertEquals("social", visits.pending)
    }
    @Test fun expiryRestoresExistingUnlockWithoutCountingOrNewEvent() {
        val visits = UsageVisitTracker()
        visits.resumed("social", "Feed", setOf("social"), true)
        visits.recheck(setOf("social"), true, setOf("social"), resetApproval = true)
        assertNull(visits.pending)
        visits.recheck(setOf("social"), true)
        assertNull(visits.pending)
    }
    @Test fun makingPendingAppAnExceptionClearsPrompt() {
        val visits = UsageVisitTracker()
        visits.resumed("camera", "Camera", setOf("camera"), true)
        visits.recheck(emptySet(), true)
        assertNull(visits.pending)
        assertNull(visits.approve())
    }
}
