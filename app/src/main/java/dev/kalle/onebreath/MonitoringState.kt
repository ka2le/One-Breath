package dev.kalle.onebreath

enum class ServiceFailure {
    START_REFUSED, PERMISSION_REFUSED, AUDIO_UNAVAILABLE;
    val explanation get() = when (this) {
        START_REFUSED -> uiText("Android refused the background start. Retry here.", "Android tillät inte start i bakgrunden. Försök igen här.")
        PERMISSION_REFUSED -> uiText("Android refused permission to run this service. Retry here or review app settings.", "Android nekade behörighet att köra tjänsten. Försök igen här eller kontrollera appinställningarna.")
        AUDIO_UNAVAILABLE -> uiText("Meditation audio could not play or another audio session interrupted it. Resume to retry the local recording.", "Meditationsljudet kunde inte spelas upp eller avbröts av annat ljud. Välj Fortsätt för att försöka spela upp den lokala inspelningen igen.")
    }
}

data class BlockingPresentation(val enabled: Boolean, val running: Boolean) {
    val stateDescription get() = when {
        !enabled -> uiText("Off", "Av")
        running -> uiText("Enabled, running", "Aktiverad, körs")
        else -> uiText("Enabled, not running", "Aktiverad, körs inte")
    }
    val active get() = enabled && running
}
