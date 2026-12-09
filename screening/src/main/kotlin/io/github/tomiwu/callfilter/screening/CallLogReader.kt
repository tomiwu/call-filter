package io.github.tomiwu.callfilter.screening

import android.content.Context
import android.database.Cursor
import android.provider.CallLog.Calls
import arrow.core.getOrElse
import io.github.tomiwu.callfilter.app.foldNullable
import io.github.tomiwu.callfilter.core.CallListEntry
import io.github.tomiwu.callfilter.core.CallLogRow
import io.github.tomiwu.callfilter.core.StoredNote
import io.github.tomiwu.callfilter.core.catching
import io.github.tomiwu.callfilter.core.listEntry

private const val ROW_TYPE = 0
private const val ROW_NUMBER = 1
private const val ROW_DATE = 2
private const val ROW_DURATION = 3

private val LOG_COLUMNS: Array<String> = arrayOf(Calls.TYPE, Calls.NUMBER, Calls.DATE, Calls.DURATION)

/** The columns of the debug provider, in this order. */
internal val ENTRY_COLUMNS: Array<String> = arrayOf("direction", "number", "started_at", "duration", "note")

/** The rows of the system call log in [cursor]. A missing number is an empty text. */
internal fun callLogRowsOf(cursor: Cursor): List<CallLogRow> =
    generateSequence { cursor.takeIf(Cursor::moveToNext) }
        .map { row ->
            CallLogRow(
                row.getInt(ROW_TYPE),
                row.getString(ROW_NUMBER).orEmpty(),
                row.getLong(ROW_DATE),
                row.getInt(ROW_DURATION),
            )
        }.toList()

/** One provider row for each entry, in the order of [ENTRY_COLUMNS]. */
internal fun fillRows(
    entries: List<CallListEntry>,
    add: (Array<Any>) -> Unit,
) = entries.forEach { entry ->
    add(arrayOf(entry.direction.code, entry.number, entry.startedAtMs, entry.durationSeconds, entry.note))
}

/**
 * The rows of the cursor that [open] gives.
 * A missing cursor, or a failure such as a missing permission, gives no rows.
 */
internal fun rowsFrom(open: () -> Cursor?): List<CallLogRow> =
    catching("call log read") {
        open().use { cursor -> cursor.foldNullable({ emptyList() }, ::callLogRowsOf) }
    }.getOrElse { emptyList() }

private fun systemRows(context: Context): List<CallLogRow> =
    rowsFrom { context.contentResolver.query(Calls.CONTENT_URI, LOG_COLUMNS, null, null, "${Calls.DATE} DESC") }

/**
 * Edge: the system call log, joined with the notes. The list is empty when the read is not allowed.
 * The debug provider uses it so the test harness can read the entries with `adb shell content query`.
 */
class CallLogReader internal constructor(
    private val rows: () -> List<CallLogRow>,
    private val notes: () -> List<StoredNote>,
) {
    constructor(context: Context) : this(
        { systemRows(context) },
        { ScreeningNoteStore(context).all().getOrElse { emptyList() } },
    )

    fun entries(): List<CallListEntry> = notes().let { stored -> rows().map { row -> listEntry(row, stored) } }
}
