package dev.kalle.onebreath

/** Disjoint app sets. The sorted first package is a stable storage key, never another visit. */
data class LinkedApps(val groups: List<Set<String>> = emptyList()) {
    fun members(pkg: String): Set<String> = groups.firstOrNull { pkg in it } ?: setOf(pkg)
    fun key(pkg: String): String = members(pkg).minOrNull()!!

    fun link(source: String, target: String): LinkedApps {
        val combined = members(source) + members(target)
        if (combined.size < 2) return this
        return LinkedApps(groups.filterNot { source in it || target in it } + listOf(combined))
    }

    fun unlink(pkg: String): LinkedApps = LinkedApps(groups.mapNotNull {
        val remaining = it - pkg
        remaining.takeIf { group -> group.size > 1 }
    })

    fun usage(pkg: String, daily: DailyOpens, allowance: Int): AppDailyUsage = AppDailyUsage(
        members(pkg).sumOf { (daily.counts[it] ?: 0).toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        allowance.coerceIn(1, MAX_DAILY_ALLOWANCE))
}

/** Merge live buckets without replaying visits or extending their earliest start. */
fun mergeRepeatWindows(values: List<RepeatOpenWindow>, now: Long, minutes: Int, boot: Int): RepeatOpenWindow? {
    val active = values.filter { it.active(now, minutes, boot) }
    if (active.isEmpty()) return null
    return RepeatOpenWindow(active.minOf { it.start },
        active.sumOf { it.count.toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), boot, active.any { it.ignored })
}
