package dev.kalle.onebreath

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.inputmethod.InputMethodManager
import androidx.core.graphics.drawable.toBitmap
import java.text.Collator

data class InstalledApp(val packageName: String, val label: String, val icon: Bitmap)

@Suppress("DEPRECATION")
fun protectedAppPackages(context: Context): Set<String> {
    val manager = context.packageManager
    val homes = manager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
        .map { it.activityInfo.packageName }.toSet()
    return homes + context.getSystemService(InputMethodManager::class.java).inputMethodList.map { it.packageName } +
        setOf(context.packageName, "android", "com.android.settings", "com.android.systemui",
        "com.google.android.permissioncontroller", "com.android.permissioncontroller")
}

@Suppress("DEPRECATION")
fun installedApps(context: Context): List<InstalledApp> {
    val manager = context.packageManager
    val excluded = protectedAppPackages(context)
    val collator = Collator.getInstance()
    return manager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .distinctBy { it.activityInfo.packageName }.filter { it.activityInfo.packageName !in excluded }
        .mapNotNull { info -> runCatching {
            InstalledApp(info.activityInfo.packageName, info.loadLabel(manager).toString(), info.loadIcon(manager).toBitmap(144, 144))
        }.getOrNull() }.sortedWith { a, b -> collator.compare(a.label, b.label) }
}
