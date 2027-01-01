package dev.kalle.onebreath

import android.content.ContentProvider
import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor

private val columns = listOf("id", "title", "startMs", "endMs")
private fun Context.itemsUri() = Uri.parse("content://$packageName.calendar/v1/items")

internal fun Context.notifyCalendarChanged() {
    contentResolver.notifyChange(itemsUri(), null, 0)
}

/** Recheck the installed signer on every read, including after replacement or reinstall. */
internal fun Context.calendarInstalled(callerUid: Int? = null): Boolean {
    val pm = packageManager
    val pkg = try {
        pm.getPackageInfo(CALENDARS_PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES)
    } catch (_: PackageManager.NameNotFoundException) {
        return false
    }
    val app = pkg.applicationInfo ?: return false
    if (!app.enabled || callerUid != null && app.uid != callerUid) return false
    if (pm.getPackagesForUid(app.uid)?.singleOrNull() != CALENDARS_PACKAGE) return false
    val signer = pkg.signingInfo?.apkContentsSigners?.singleOrNull() ?: return false
    return matchesCalendarSigner(signer.toByteArray())
}

class CalendarProvider : ContentProvider() {
    override fun onCreate() = true

    // Both framework query overloads delegate here. Do not initialize the service/UI store on a Binder thread.
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val ctx = requireNotNull(context)
        if (callingPackage != CALENDARS_PACKAGE || !ctx.calendarInstalled(Binder.getCallingUid())) {
            throw SecurityException("Calendar access denied")
        }
        val items = ctx.itemsUri()
        require(uri.buildUpon().clearQuery().build() == items) { "Unknown calendar URI" }
        require(selection == null && selectionArgs == null && sortOrder == null) { "Unsupported query arguments" }
        val fields = projection?.toList() ?: columns
        require(fields.isNotEmpty() && fields.all { it in columns }) { "Unknown calendar column" }
        fun bound(key: String) = requireNotNull(uri.getQueryParameters(key).singleOrNull()?.toLongOrNull()) {
            "Expected one epoch millisecond value for $key"
        }
        val from = bound("from")
        val to = bound("to")
        val snapshot = ctx.getSharedPreferences("one_breath", Context.MODE_PRIVATE).all
        val enabled = (snapshot[CALENDAR_SHARING] ?: true) == true
        return MatrixCursor(fields.toTypedArray()).apply {
            setNotificationUri(ctx.contentResolver, items)
            setExtras(Bundle().apply { putBoolean("enabled", enabled) })
            if (enabled) snapshot.asSequence()
                .mapNotNull { (key, value) -> CalendarMeditation.decode(key, value) }
                .filter { it.overlaps(from, to) }
                .sortedBy { it.startMs }
                .forEach { item ->
                    val row = newRow()
                    for (field in fields) row.add(when (field) {
                        "id" -> item.id
                        "title" -> item.title
                        "startMs" -> item.startMs
                        "endMs" -> item.endMs
                        else -> error("Unknown calendar column")
                    })
                }
        }
    }

    // No MIME metadata, file handles, RPC or mutations, even for the trusted reader.
    override fun getType(uri: Uri): String? = null
    private fun denied(): Nothing = throw SecurityException("Unsupported calendar operation")
    override fun insert(uri: Uri, values: ContentValues?): Uri = denied()
    override fun bulkInsert(uri: Uri, values: Array<out ContentValues>): Int = denied()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = denied()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = denied()
    override fun applyBatch(operations: ArrayList<ContentProviderOperation>): Array<ContentProviderResult> = denied()
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle = denied()
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = denied()
}
