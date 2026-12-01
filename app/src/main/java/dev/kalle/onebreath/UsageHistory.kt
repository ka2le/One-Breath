package dev.kalle.onebreath

import android.app.usage.UsageStatsManager
import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Android's available daily aggregates, not a reconstructed or fabricated event timeline. */
fun readAppUsageDays(context: Context): Map<LocalDate,Long> {
    if (!context.hasUsageAccess()) return emptyMap()
    val zone = ZoneId.systemDefault()
    val begin = LocalDate.now().minusDays(60).atStartOfDay(zone).toInstant().toEpochMilli()
    val excluded = protectedAppPackages(context) - context.packageName - "com.android.settings"
    return context.getSystemService(UsageStatsManager::class.java)
        .queryUsageStats(UsageStatsManager.INTERVAL_DAILY,begin,System.currentTimeMillis()).orEmpty()
        .filter { it.packageName !in excluded && it.totalTimeInForeground >= 0 }
        .groupBy { Instant.ofEpochMilli(it.firstTimeStamp).atZone(zone).toLocalDate() }
        .mapValues { (_,apps) -> apps.sumOf { it.totalTimeInForeground } }
}
