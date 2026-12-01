package dev.kalle.onebreath

const val DEFAULT_DAILY_ALLOWANCE = 10
const val MAX_DAILY_ALLOWANCE = 999

data class AppDailyUsage(val opens: Int = 0, val allowed: Int = DEFAULT_DAILY_ALLOWANCE) {
    val exceeded get() = opens > allowed
    val reached get() = opens >= allowed
    val counter get() = "$opens/$allowed"
}

/** Only the current local day's aggregate is retained, never a list of visits. */
data class DailyOpens(val day: String, val counts: Map<String, Int> = emptyMap()) {
    fun forDay(today: String) = if (day == today) this else DailyOpens(today)
    fun record(pkg: String, today: String): DailyOpens {
        val current = forDay(today)
        val count = current.counts[pkg] ?: 0
        return current.copy(counts = current.counts + (pkg to if (count == Int.MAX_VALUE) count else count + 1))
    }
    fun usage(pkg: String, allowance: Int = DEFAULT_DAILY_ALLOWANCE) =
        AppDailyUsage(counts[pkg] ?: 0, allowance.coerceIn(1, MAX_DAILY_ALLOWANCE))
}
