package dev.kalle.onebreath

/** A continuous visit is approved once. Leaving for another app arms the next visit. */
class GatePolicy {
    private var foreground: String? = null
    private var approved: String? = null
    var pending: String? = null
        private set

    fun foreground(packageName: String, selected: Set<String>, enabled: Boolean, unlocked: Set<String> = emptySet()): String? {
        if (packageName != foreground) {
            foreground = packageName
            approved = null
            pending = null
        }
        if (!enabled || packageName !in selected) { pending = null; approved = null; return null }
        if (packageName in unlocked) { approved = packageName; pending = null; return null }
        if (packageName == approved) return null
        if (pending == packageName) return null
        pending = packageName
        return packageName
    }
    fun approve(): String? {
        val pkg = pending ?: return null
        approved = pkg; pending = null
        return pkg
    }
    fun reset() { foreground = null; approved = null; pending = null }
}
