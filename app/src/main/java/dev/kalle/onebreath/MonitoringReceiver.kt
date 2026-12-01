package dev.kalle.onebreath

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** Android permits foreground-service recovery from these system broadcasts. */
class MonitoringReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        try {
            AppPauseService.reconcile(context)
        } catch (error: IllegalStateException) {
            // Vendor/user restrictions can still deny recovery. Visible UI retries on resume.
            Log.w("OneBreath", "Android denied monitoring recovery", error)
        } catch (error: SecurityException) {
            Log.w("OneBreath", "Monitoring access unavailable during recovery", error)
        }
    }
}
