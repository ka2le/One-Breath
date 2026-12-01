package dev.kalle.onebreath

enum class BlockingMode { USAGE_LIMITS, REPEAT_OPENS }

const val DEFAULT_REPEAT_MAX = 5
const val DEFAULT_REPEAT_MINUTES = 10

/** One fixed elapsed-time bucket, never a list of individual app transitions. */
data class RepeatOpenWindow(val start: Long = 0, val count: Int = 0, val boot: Int = -1, val ignored: Boolean = false) {
    fun active(now: Long, minutes: Int, currentBoot: Int) = count > 0 && boot == currentBoot &&
        now >= start && now - start < minutes.coerceIn(1, 180) * 60_000L

    fun record(now: Long, minutes: Int, currentBoot: Int): RepeatOpenWindow =
        if (active(now, minutes, currentBoot)) copy(count = if (count == Int.MAX_VALUE) count else count + 1)
        else RepeatOpenWindow(now, 1, currentBoot)

    fun usage(now: Long, maximum: Int, minutes: Int, currentBoot: Int) =
        AppDailyUsage(if (active(now, minutes, currentBoot)) count else 0, maximum.coerceIn(1, MAX_DAILY_ALLOWANCE))

    fun remaining(now: Long, minutes: Int, currentBoot: Int) =
        if (active(now, minutes, currentBoot)) minutes.coerceIn(1, 180) * 60_000L - (now - start) else 0L

    fun shouldPause(now: Long, maximum: Int, minutes: Int, currentBoot: Int) =
        !ignored && usage(now, maximum, minutes, currentBoot).exceeded

    fun ignore(now: Long, minutes: Int, currentBoot: Int) =
        if (active(now, minutes, currentBoot)) copy(ignored = true) else this
}

fun repeatWindowTime(remainingMs: Long): String {
    val seconds = (remainingMs.coerceAtLeast(0) + 999) / 1_000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
