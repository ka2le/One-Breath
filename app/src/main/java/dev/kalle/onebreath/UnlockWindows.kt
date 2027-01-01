package dev.kalle.onebreath

const val DEFAULT_UNLOCK_MINUTES = 10

data class UnlockWindows(val boot: Int, val deadlines: Map<String, Long> = emptyMap()) {
    fun active(now: Long, currentBoot: Int): Set<String> =
        if (currentBoot != boot) emptySet() else deadlines.filterValues { it > now }.keys
    fun grant(pkg: String, now: Long, minutes: Int, currentBoot: Int): UnlockWindows =
        UnlockWindows(currentBoot, deadlines.filter { boot == currentBoot && it.value > now } +
            (pkg to (now + minutes.coerceIn(1, 180) * 60_000L)))
}
