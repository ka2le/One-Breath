package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class AppLanguageTest {
    @Test fun englishByDefaultAndLiveSwitchWithoutChangingContent() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("sv-SE"))
            AppLanguage.restore(null)
            assertFalse(AppLanguage.swedish)
            AppLanguage.restore("unsupported")
            assertFalse(AppLanguage.swedish)
            val starter = MeditationPreset("default-timer", "Default", initialTimerConfiguration())
            val named = starter.copy(id = "my-own")
            assertEquals("Default", starter.displayName)
            AppLanguage.restore("sv")
            assertEquals("Standard", starter.displayName)
            assertEquals("Default", named.displayName)
            assertEquals("Default", starter.name)
            assertEquals("Guidad andning", MeditationType.BREATH.label)
            assertEquals("Intervall", ChimeEvent.INTERVAL.label)
            assertEquals("interval", ChimeEvent.INTERVAL.key)
            assertEquals("Mån", reminderWeekdayLabel(java.time.DayOfWeek.MONDAY))
            assertEquals("Det har gått 1 dag sedan din senaste meditation.", meditationReminderText(1, true))
            AppLanguage.restore("en")
            assertEquals("Interval", ChimeEvent.INTERVAL.label)
        } finally {
            AppLanguage.restore(null)
            Locale.setDefault(original)
        }
    }
}
