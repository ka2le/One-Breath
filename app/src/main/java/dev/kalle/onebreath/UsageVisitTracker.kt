package dev.kalle.onebreath

/** Wall time indexes UsageEvents. Elapsed time includes sleep but ignores clock changes. */
internal data class UsageCursor(
    val time: Long, val elapsed: Long, val inactive: Boolean = false, val epoch: Long = time
) {
    /** Null discards the previous visit and starts a fresh epoch. */
    fun queryStart(now: Long, elapsedNow: Long): Long? {
        val gap = now - time
        if (gap < 0 || (gap > 10_000 && !inactive)) return null
        if (inactive) {
            if (kotlin.math.abs(gap - (elapsedNow - elapsed)) > 2_000) return null
            // The first unlocked poll may follow hours of sleep. Never replay the locked interval.
            return maxOf(time, now - 2_000)
        }
        return maxOf(epoch, time - 2_000)
    }
}

/** Usage events are batched. Resolve the whole batch before drawing a prompt. */
class UsageVisitTracker(private val ignored: Set<String> = emptySet()) {
    private val policy = GatePolicy()
    var foreground: String? = null
        private set
    private var activity: String? = null
    private var pausedAt: Long? = null
    val pending get() = policy.pending

    fun resumed(pkg: String, className: String?, selected: Set<String>, enabled: Boolean, unlocked: Set<String> = emptySet()) {
        if (pkg in ignored) return
        foreground = pkg; activity = className; pausedAt = null
        policy.foreground(pkg, selected, enabled, unlocked)
    }
    fun paused(pkg: String, className: String?, now: Long) {
        if (pkg == foreground && className == activity) pausedAt = now
    }
    fun settle(now: Long) {
        // A brief gap between two activities in the same app is still one visit.
        if (pausedAt?.let { now - it >= 800 } == true) reset()
    }
    fun approve(): String? = policy.approve()
    /** Rules can change/expire without Android publishing another resume event. */
    fun recheck(selected: Set<String>, enabled: Boolean, unlocked: Set<String> = emptySet(), resetApproval: Boolean = false) {
        if (resetApproval) policy.reset()
        foreground?.let { policy.foreground(it, selected, enabled, unlocked) }
    }
    fun reset() { foreground = null; activity = null; pausedAt = null; policy.reset() }
}
