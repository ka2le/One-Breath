package dev.kalle.onebreath

enum class ServiceFailure {
    START_REFUSED, PERMISSION_REFUSED, AUDIO_UNAVAILABLE;
    val explanation get() = when (this) {
        START_REFUSED -> "Android refused the background start. Retry here."
        PERMISSION_REFUSED -> "Android refused permission to run this service. Retry here or review app settings."
        AUDIO_UNAVAILABLE -> "Guided Meditation audio could not play or another audio session interrupted it. Resume to retry the bundled recording."
    }
}

data class BlockingPresentation(val enabled: Boolean, val running: Boolean) {
    val stateDescription get() = when {
        !enabled -> "Off"
        running -> "Enabled, running"
        else -> "Enabled, not running"
    }
    val active get() = enabled && running
}
