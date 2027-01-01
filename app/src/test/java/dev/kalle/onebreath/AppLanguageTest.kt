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
            assertEquals("Andning", MeditationType.BREATH.label)
            assertEquals("Djupandning", MeditationType.DEEP_BREATH.label)
            assertEquals("Delad uppmärksamhet", MeditationType.TOGETHER.label)
            assertEquals("Intervall", ChimeEvent.INTERVAL.label)
            assertEquals("Intervall · Av", ChimeEvent.INTERVAL.queueHeading(false))
            assertEquals("interval", ChimeEvent.INTERVAL.key)
            assertEquals("Mån", reminderWeekdayLabel(java.time.DayOfWeek.MONDAY))
            assertEquals("Det har gått 1 dag sedan din senaste meditation.", meditationReminderText(1, true))
            AppLanguage.restore("en")
            assertEquals("Interval", ChimeEvent.INTERVAL.label)
            assertEquals("Interval · Off", ChimeEvent.INTERVAL.queueHeading(false))
            assertEquals("Interval", ChimeEvent.INTERVAL.queueHeading(true))
            assertEquals("Start", ChimeEvent.START.queueHeading(false))
            assertEquals("End", ChimeEvent.END.queueHeading(false))
        } finally {
            AppLanguage.restore(null)
            Locale.setDefault(original)
        }
    }
}
