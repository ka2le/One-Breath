package dev.kalle.onebreath

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.DayOfWeek
import java.time.temporal.ChronoUnit

/** Independent rules; no session timestamps or reminder-delivery timeline. */
data class MeditationReminder(
    val id: String,
    val days: Int = 0,
    val hour: Int = 20,
    val minute: Int = 0,
    val enabled: Boolean = true,
    /** ISO weekday numbers (Monday=1); legacy rules default to every day. */
    val weekdays: Set<Int> = (1..7).toSet(),
)

/** Latest removal only. Keep the delivery day so Undo cannot replay today's alarm. */
internal data class ReminderDeletion(val rule: MeditationReminder, val index: Int, val considered: String?) {
    fun restoreInto(rules: List<MeditationReminder>): List<MeditationReminder> =
        if (rules.any { it.id == rule.id }) rules
        else rules.toMutableList().apply { add(index.coerceIn(0, size), rule) }
}

internal enum class NotificationRoute { REQUEST, APP, CHANNEL }

internal fun reminderNotificationRoute(
    canRequest: Boolean, appAllowed: Boolean, previouslyAsked: Boolean, showRationale: Boolean
): NotificationRoute = when {
    canRequest && (!previouslyAsked || showRationale) -> NotificationRoute.REQUEST
    !appAllowed -> NotificationRoute.APP
    else -> NotificationRoute.CHANNEL
}

fun missedMeditationDays(today: LocalDate, lastCompleted: LocalDate?, trackingSince: LocalDate): Int =
    ChronoUnit.DAYS.between(lastCompleted ?: trackingSince, today).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

fun reminderEligible(rule: MeditationReminder, today: LocalDate, lastCompleted: LocalDate?, trackingSince: LocalDate): Boolean =
    rule.enabled && today.dayOfWeek.value in normalizedReminderWeekdays(rule.weekdays) && lastCompleted != today && (lastCompleted == null || lastCompleted < today) &&
        missedMeditationDays(today, lastCompleted, trackingSince) >= rule.days

internal data class ReminderDelivery(val considered: LocalDate, val next: Instant, val dueToday: Boolean)

/** A late alarm consumes only its scheduled day, even when it arrives after midnight. */
internal fun MeditationReminder.delivery(at: Instant, now: Instant, zone: ZoneId, previous: LocalDate?): ReminderDelivery {
    val date = at.atZone(zone).toLocalDate()
    val fresh = previous == null || date > previous
    val considered = maxOf(previous ?: date, date)
    return ReminderDelivery(considered, nextReminderTime(this, now, zone, considered),
        fresh && date == now.atZone(zone).toLocalDate())
}

/** Calendar time, not 24-hour durations: DST gaps move forward; overlaps use the first occurrence. */
fun nextReminderTime(rule: MeditationReminder, now: Instant, zone: ZoneId, considered: LocalDate? = null): Instant {
    var day = now.atZone(zone).toLocalDate()
    if (considered != null && considered >= day) day = considered.plusDays(1)
    val time = LocalTime.of(rule.hour.coerceIn(0, 23), rule.minute.coerceIn(0, 59))
    val weekdays = normalizedReminderWeekdays(rule.weekdays)
    repeat(8) {
        val next = day.atTime(time).atZone(zone).toInstant()
        if (day.dayOfWeek.value in weekdays && next > now) return next
        day = day.plusDays(1)
    }
    error("Reminder must have at least one weekday")
}

/** Missing/invalid saved sets recover to the legacy daily schedule. Never feed an empty set to alarms. */
fun normalizedReminderWeekdays(days: Set<Int>): Set<Int> = days.filter { it in 1..7 }.toSet().ifEmpty { (1..7).toSet() }

fun reminderWeekdayLabel(day: DayOfWeek): String = day.getDisplayName(java.time.format.TextStyle.SHORT, AppLanguage.locale)
    .trimEnd('.').replaceFirstChar { it.uppercase() }

fun reminderWeekdaysSummary(weekdays: Set<Int>): String = when (weekdays) {
    (1..7).toSet() -> uiText("Every day", "Varje dag")
    (1..5).toSet() -> uiText("Weekdays", "Vardagar")
    setOf(6, 7) -> uiText("Weekends", "Helger")
    else -> weekdays.sorted().joinToString(" · ") { reminderWeekdayLabel(DayOfWeek.of(it)) }
}

fun meditationReminderText(days: Int, hasCompletion: Boolean): String = when {
    days == 0 -> uiText("No meditation completed today.", "Ingen slutförd meditation i dag.")
    hasCompletion -> (if (AppLanguage.swedish) "Det har gått $days ${if (days == 1) "dag" else "dagar"} sedan din senaste meditation." else "It's been $days ${if (days == 1) "day" else "days"} since your last meditation.")
    else -> (if (AppLanguage.swedish) "Det har gått $days ${if (days == 1) "dag" else "dagar"} utan en slutförd meditation." else "It's been $days ${if (days == 1) "day" else "days"} without a completed meditation.")
}
