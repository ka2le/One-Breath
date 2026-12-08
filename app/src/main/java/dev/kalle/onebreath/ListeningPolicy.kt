package dev.kalle.onebreath

/** Background listening uses the same approval boundaries as the visible pause. */
enum class ListeningDecision { ALLOW, COUNT, WARN, OPEN_APP }

fun listeningDecision(active: Boolean, blockAll: Boolean, unlocked: Boolean, task: Boolean,
    repeat: Boolean, reached: Boolean, repeatPaused: Boolean, confirmed: Boolean): ListeningDecision = when {
    blockAll -> ListeningDecision.OPEN_APP
    !active -> ListeningDecision.ALLOW
    !repeat && unlocked -> ListeningDecision.ALLOW
    task && (!repeat || repeatPaused) -> ListeningDecision.OPEN_APP
    (if (repeat) repeatPaused else reached) && !confirmed -> ListeningDecision.WARN
    else -> ListeningDecision.COUNT
}
