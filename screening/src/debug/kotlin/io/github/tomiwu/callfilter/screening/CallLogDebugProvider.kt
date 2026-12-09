package io.github.tomiwu.callfilter.screening

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import io.github.tomiwu.callfilter.app.foldNullable
import io.github.tomiwu.callfilter.core.CallListEntry

/**
 * Debug builds only: a read-only view of the call list with its notes, for the test harness.
 * Rows: direction, number, started_at, duration, note. It has no insert, update or delete.
 * The data is the same that the call list shows: the system call log and the notes on the phone.
 */
class CallLogDebugProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor =
        MatrixCursor(ENTRY_COLUMNS).also { cursor ->
            fillRows(entriesOf(context)) { row -> cursor.addRow(row) }
        }

    override fun getType(uri: Uri): String = "vnd.android.cursor.dir/vnd.io.github.tomiwu.callfilter.calllog"

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<String>?,
    ): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String>?,
    ): Int = 0
}

/** The entries of the call list. A provider without a context has none. */
private fun entriesOf(context: Context?): List<CallListEntry> =
    context.foldNullable({ emptyList() }) { host -> CallLogReader(host.applicationContext).entries() }
