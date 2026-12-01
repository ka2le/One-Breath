package dev.kalle.onebreath

import java.util.Locale

/** A boot-scoped deadline; clock changes and screen-off cannot extend a block. */
data class BlockAllSession(val deadline: Long = 0, val boot: Int = -1) {
    fun remaining(now: Long, currentBoot: Int): Long =
        if (boot == currentBoot) (deadline - now).coerceAtLeast(0) else 0

    companion object {
        fun start(minutes: Int, now: Long, boot: Int) = BlockAllSession(now + minutes.coerceIn(1, 180) * 60_000L, boot)
    }
}

fun blockAllTime(remainingMs: Long): String {
    val seconds = (remainingMs.coerceAtLeast(0) + 999) / 1000
    return "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
}

/** Global exceptions override regular selections only for the duration of Block all. */
fun blockedByRules(pkg: String, selected: Set<String>, enabled: Boolean, all: Boolean,
    exceptions: Set<String>, protected: Set<String>): Boolean = pkg !in protected &&
    if (all) pkg !in exceptions else enabled && pkg in selected

/** Conservative, offline suggestions. These seed once, so user removals are never re-added. */
fun suggestBlockAllException(pkg: String, label: String): Boolean {
    val known = setOf(
        "com.sec.android.app.popupcalculator", "com.google.android.calculator", "com.android.calculator2",
        "com.samsung.android.calendar", "com.google.android.calendar", "com.android.calendar",
        "com.google.android.apps.maps", "com.waze", "com.here.app.maps", "com.sygic.aura",
        "com.sec.android.app.camera", "com.android.camera", "com.android.camera2", "com.google.android.GoogleCamera",
        "com.sec.android.app.clockpackage", "com.google.android.deskclock", "com.android.deskclock",
        "com.sec.android.app.myfiles", "com.google.android.documentsui", "com.android.documentsui", "com.google.android.apps.nbu.files",
        "com.samsung.android.dialer", "com.google.android.dialer", "com.android.dialer",
        "com.samsung.android.app.contacts", "com.google.android.contacts", "com.android.contacts",
        "com.samsung.android.messaging", "com.google.android.apps.messaging", "com.android.mms",
        "com.samsung.android.spay", "com.google.android.apps.walletnfcrel",
        "com.bankid.bus", "com.bankid.buspersonal", "com.nordea.android", "com.nordea.mobilebank",
        "se.swedbank.mobil", "se.seb.privatkund", "com.handelsbanken.mobile.android",
        "com.danskebank.mobilebank3.se", "com.revolut.revolut", "com.transferwise.android",
        "com.bitwarden.vault", "com.onepassword.android", "com.azure.authenticator", "com.google.android.apps.authenticator2"
    )
    val words = label.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+"))
    val useful = setOf("calculator", "kalkylator", "calendar", "kalender", "maps", "kartor", "camera", "kamera",
        "clock", "klocka", "bankid", "nordea", "swedbank", "handelsbanken", "seb", "revolut", "authenticator")
    return pkg in known || words.any { it in useful }
}
