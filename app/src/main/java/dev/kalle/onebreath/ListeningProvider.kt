package dev.kalle.onebreath

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Narrow local IPC: only the installed Buds UID can approve its own listening. */
class ListeningProvider : ContentProvider() {
    private data class Challenge(val token: String, val state: String, val until: Long)
    private var challenge: Challenge? = null // Main thread only; process death cancels approval.
    private var listeningVisit: String? = null
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = requireNotNull(context)
        require(method == "listen.v1" || method == "listen.end.v1") { "Unsupported listening protocol" }
        val packages = ctx.packageManager.getPackagesForUid(Binder.getCallingUid()).orEmpty()
        if (BUDS !in packages) throw SecurityException("Only Buds can request its listening approval")
        val task = FutureTask {
            val visit = extras?.getString("visit") ?: "default"
            if (method == "listen.end.v1") {
                if (listeningVisit == visit) {
                    if (!ctx.breathStore.budsVisible) ctx.breathStore.listeningVisitCounted = false
                    challenge = null; listeningVisit = null
                }
                Bundle.EMPTY
            } else request(extras?.getString("confirmation"), visit, extras?.getString("uiLanguage") == "sv")
        }
        if (Looper.myLooper() == Looper.getMainLooper()) task.run() else Handler(Looper.getMainLooper()).post(task)
        return try { task.get(3, TimeUnit.SECONDS) } catch (error: Exception) { task.cancel(false); throw error }
    }
    private fun request(confirmation: String?, visit: String, swedish: Boolean): Bundle {
        // The receiving player also reads this warning aloud. Older clients expect English.
        fun warningText(en: String, sv: String) = if (swedish) sv else en
        val store = requireNotNull(context).breathStore
        val now = SystemClock.elapsedRealtime()
        val today = LocalDate.now()
        val blockAllActive = store.blockAllRemaining() > 0
        val active = !blockAllActive && store.enabled.value && BUDS in store.selected.value
        val all = blockAllActive && BUDS !in store.exceptions.value
        val repeat = store.mode(BUDS) == BlockingMode.REPEAT_OPENS
        val unlocked = BUDS in store.unlockedPackages(now)
        // A visible visit already recorded by monitoring is the same repeat visit.
        if (active && !all && repeat && (!store.listeningVisitCounted || listeningVisit != visit) && !store.budsVisible) {
            store.recordRepeatOpen(BUDS, now)
            store.listeningVisitCounted = true
        }
        listeningVisit = visit
        val usage = if (repeat) store.repeatUsage(BUDS, now) else store.usage(BUDS)
        val state = "$today:${store.rulesRevision.value}:$repeat:${usage.opens}:${usage.allowed}:$all:$unlocked:$visit"
        val previous = challenge
        val confirmed = confirmation != null && previous?.token == confirmation && previous.state == state && now < previous.until
        val decision = listeningDecision(active, all, unlocked, store.taskUnlock.value[BUDS] == true,
            repeat, usage.reached, store.repeatShouldPause(BUDS, now), confirmed)
        val result = Bundle().apply {
            putInt("version", 1)
            putString("uiLanguage", if (swedish) "sv-SE" else "en")
        }
        when (decision) {
            ListeningDecision.OPEN_APP -> {
                challenge = null
                result.putString("status", "blocked")
                result.putString("message", if (all) warningText("One Breath: Block all is active. Open One Breath to change it.", "One Breath: Blockera allt är aktiverat. Öppna One Breath för att ändra det.")
                    else warningText("One Breath: complete Task unlock in Buds on your screen before listening.", "One Breath: Lös uppgiften för upplåsning i Buds på skärmen innan du lyssnar."))
            }
            ListeningDecision.WARN -> {
                val next = if (previous?.state == state && now < previous.until) previous
                    else Challenge(UUID.randomUUID().toString(), state, now + 120_000)
                challenge = next
                val days = currentLimitStreak(store.history.value, today)
                result.putString("status", "warn")
                result.putString("confirmation", next.token)
                result.putString("message", warningText("One Breath: maximum reached.", "One Breath: Gränsen är nådd.") +
                    (if (days > 0) (if (swedish) " Om du fortsätter bryts din svit på $days ${if (days == 1) "dag" else "dagar"}." else " Continuing will break your $days day streak.") else "") + warningText(" Press Play again to listen.", " Tryck på Spela upp igen för att lyssna."))
            }
            ListeningDecision.ALLOW, ListeningDecision.COUNT -> {
                challenge = null
                if (decision == ListeningDecision.COUNT) {
                    if (repeat) store.approveRepeatOpen(BUDS, now)
                    else { store.recordOpen(BUDS); store.unlock(BUDS, now) }
                }
                result.putString("status", "allowed")
            }
        }
        return result
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    companion object { const val BUDS = "dev.kalle.podcasts" }
}
