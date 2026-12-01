package dev.kalle.onebreath

import android.app.ForegroundServiceStartNotAllowedException
import android.os.Build
import android.util.Log

/** Android may refuse either the launch or the later promotion, including OEM sticky restarts. */
internal fun tryForegroundServiceStart(component: String, onFailure: (ServiceFailure) -> Unit = {}, start: () -> Unit): Boolean = try {
    start()
    true
} catch (failure: IllegalStateException) {
    if (Build.VERSION.SDK_INT < 31 || failure !is ForegroundServiceStartNotAllowedException) throw failure
    Log.w("OneBreath", "$component: foreground service start refused; reopen to retry", failure)
    onFailure(ServiceFailure.START_REFUSED)
    false
} catch (failure: SecurityException) {
    Log.w("OneBreath", "$component: foreground service permission refused", failure)
    onFailure(ServiceFailure.PERMISSION_REFUSED)
    false
}
