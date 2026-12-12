package dev.kalle.onebreath

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Preserve the investigated date when changing scale or crossing local midnight. */
fun historyPeriodEnd(today: LocalDate, selected: LocalDate, count: Int): LocalDate {
    require(count > 0)
    val age = java.time.temporal.ChronoUnit.DAYS.between(selected, today).coerceAtLeast(0)
    return today.minusDays((age / count) * count)
}

data class DayRecord(
    val meditationMs: Long = 0,
    val sessions: Int = 0,
    val blockingTracked: Boolean = false,
    val limitExceeded: Boolean = false,
    val opens: Int = 0,
    val appUsageMs: Long? = null,
    val registeredSessions: Int = 0
) {
    val withinLimits get() = blockingTracked && !limitExceeded
    val completedSessions get() = sessions + registeredSessions

    fun registerMeditation() = copy(registeredSessions = registeredSessions + 1)
    fun undoRegisteredMeditation() = copy(registeredSessions = (registeredSessions - 1).coerceAtLeast(0))
}

data class Streak(val current: Int, val longest: Int)

const val DEFAULT_MEDITATION_STREAK_GAP = 3
const val MAX_MEDITATION_STREAK_GAP = 30

/** Count actual meditation days, allowing up to [gapDays] calendar days between them. */
fun meditationStreak(days: Set<LocalDate>, today: LocalDate, gapDays: Int = DEFAULT_MEDITATION_STREAK_GAP): Streak {
    val gap = gapDays.coerceIn(1, MAX_MEDITATION_STREAK_GAP).toLong()
    val eligible = days.filter { it <= today }.sorted()
    var longest = 0
    var run = 0
    var previous: LocalDate? = null
    for (day in eligible) {
        run = if (previous != null && java.time.temporal.ChronoUnit.DAYS.between(previous, day) <= gap) run + 1 else 1
        longest = maxOf(longest, run)
        previous = day
    }
    val current = if (previous != null && java.time.temporal.ChronoUnit.DAYS.between(previous, today) <= gap) run else 0
    return Streak(current, longest)
}

/** Display status is separate from completed-day scoring: today cannot earn a day yet. */
enum class LimitDayStatus(private val labelEn: String) {
    NOT_TRACKED("Not tracked"), ON_TRACK("On track · today"), WITHIN_LIMITS("Within limits"), OVER_LIMIT("Over limit");

    val label: String get() = enumText(labelEn)
}
fun limitDayStatus(day: LocalDate, today: LocalDate, record: DayRecord?): LimitDayStatus = when {
    day > today || record?.blockingTracked != true -> LimitDayStatus.NOT_TRACKED
    record.limitExceeded -> LimitDayStatus.OVER_LIMIT
    day == today -> LimitDayStatus.ON_TRACK
    else -> LimitDayStatus.WITHIN_LIMITS
}
fun completedLimitValue(day: LocalDate, today: LocalDate, record: DayRecord?): Long? =
    if (day >= today || record?.blockingTracked != true) null else if (record.limitExceeded) 0 else 1

fun streak(days: Set<LocalDate>, today: LocalDate, completedDaysOnly: Boolean = false): Streak {
    val eligible = days.filter { if (completedDaysOnly) it < today else it <= today }.sorted()
    var longest = 0; var run = 0; var previous: LocalDate? = null
    for (day in eligible) {
        run = if (previous?.plusDays(1) == day) run + 1 else 1
        longest = maxOf(longest, run); previous = day
    }
    val set = eligible.toSet()
    val end = if (!completedDaysOnly && today in set) today else today.minusDays(1)
    return Streak(consecutiveDaysEnding(end) { it in set }, longest)
}

fun currentLimitStreak(history: Map<LocalDate, DayRecord>, today: LocalDate): Int {
    if (history[today]?.limitExceeded == true) return 0
    return consecutiveDaysEnding(today.minusDays(1)) { history[it]?.withinLimits == true }
}

private inline fun consecutiveDaysEnding(end: LocalDate, qualifies: (LocalDate) -> Boolean): Int {
    var day = end
    var count = 0
    while (qualifies(day)) {
        count++
        day = day.minusDays(1)
    }
    return count
}

/** Split actual running time at local midnight, including DST days; paused time never enters here. */
fun splitRunningTime(startMs: Long, endMs: Long, zone: ZoneId): Map<LocalDate, Long> {
    val result = mutableMapOf<LocalDate, Long>()
    var cursor = startMs
    while (cursor < endMs) {
        val day = Instant.ofEpochMilli(cursor).atZone(zone).toLocalDate()
        val end = minOf(endMs, day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
        if (end <= cursor) break
        result[day] = (result[day] ?: 0) + end - cursor
        cursor = end
    }
    return result
}

fun periodDelta(values: List<Long?>, previous: List<Long?>): Double? {
    if (values.isEmpty() || values.size != previous.size || values.any { it == null } || previous.any { it == null }) return null
    val before = previous.sumOf { it!! }
    if (before == 0L) return null
    return (values.sumOf { it!! } - before).toDouble() * 100 / before
}

const val DEFAULT_UNLOCK_MINUTES = 10

data class UnlockWindows(val boot: Int, val deadlines: Map<String, Long> = emptyMap()) {
    fun active(now: Long, currentBoot: Int): Set<String> =
        if (currentBoot != boot) emptySet() else deadlines.filterValues { it > now }.keys
    fun grant(pkg: String, now: Long, minutes: Int, currentBoot: Int): UnlockWindows =
        UnlockWindows(currentBoot, deadlines.filter { boot == currentBoot && it.value > now } +
            (pkg to (now + minutes.coerceIn(1, 180) * 60_000L)))
}
