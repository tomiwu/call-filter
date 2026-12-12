package io.github.tomiwu.callfilter.screening

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.provider.CallLog.Calls
import arrow.core.getOrElse
import io.github.tomiwu.callfilter.app.foldNullable
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallLogKey
import io.github.tomiwu.callfilter.core.NOTE_MATCH_WINDOW_MS
import io.github.tomiwu.callfilter.core.catching
import io.github.tomiwu.callfilter.core.sameNumber

/** A system call-log row, as much of it as the marker needs. */
internal data class LogRow(
    val id: Long,
    val number: String,
    val startedAtMs: Long,
)

/** Edge: the reads and writes of the system call log. A fake takes its place in a unit test. */
internal interface CallLogUpdates {
    /** The rows that started within [fromMs] to [toMs]. It may be empty before Telecom has written the row. */
    fun rowsBetween(
        fromMs: Long,
        toMs: Long,
    ): List<LogRow>

    /** Sets the type of the rows to missed and unread. Gives the number of rows that changed. */
    fun markMissed(ids: List<Long>): Int
}

/** The rows of [rows] that belong to [key]: the same number, and the start within the match window. */
internal fun rowIdsFor(
    key: CallLogKey,
    rows: List<LogRow>,
): List<Long> = rows.filter { row -> sameNumber(row.number, key.number) }.map { row -> row.id }

private const val TRIES = 5
private const val WAIT_MS = 1_000L

/**
 * Edge: a caller who left during the ring is a missed call in the call list, with the note of the app.
 * Telecom logs the call as an answered one, because the filter answered it. The marker changes the type of the row.
 * Telecom writes the row a little after the call ends, so the marker asks again up to [TRIES] times.
 * It never logs a number.
 */
internal class MissedMarker(
    private val log: CallLogUpdates,
    private val sleep: (Long) -> Unit,
) {
    /** True when a row was marked. */
    fun mark(key: CallLogKey): Boolean =
        tryUntil(TRIES) { markOnce(key) || waited() }.also { done -> logStep("calllog", "missed marked=$done") }

    private fun markOnce(key: CallLogKey): Boolean =
        rowIdsFor(key, log.rowsBetween(key.startedAtMs - NOTE_MATCH_WINDOW_MS, key.startedAtMs + NOTE_MATCH_WINDOW_MS))
            .let { ids -> ids.isNotEmpty() && log.markMissed(ids) > 0 }

    private fun waited(): Boolean = sleep(WAIT_MS).let { false }
}

private const val LOG_ID = 0
private const val LOG_NUMBER = 1
private const val LOG_DATE = 2

/** The rows of [cursor] in order. A missing number is an empty text. */
internal fun logRowsOf(cursor: Cursor): List<LogRow> =
    generateSequence { cursor.takeIf(Cursor::moveToNext) }
        .map { row -> LogRow(row.getLong(LOG_ID), row.getString(LOG_NUMBER).orEmpty(), row.getLong(LOG_DATE)) }
        .toList()

/** The rows of the cursor that [open] gives. A missing cursor, or a failure (no permission), gives none. */
internal fun logRowsFrom(open: () -> Cursor?): List<LogRow> =
    catching("call log rows") {
        open().use { cursor -> cursor.foldNullable({ emptyList() }, ::logRowsOf) }
    }.getOrElse { emptyList() }

/** The number of rows that [update] changed. A failure, such as a missing permission, changes none. */
internal fun changedRows(update: () -> Int): Int = catching("call log update", update).getOrElse { 0 }

/** Edge: the system call log through the content resolver. It has no branch of its own. */
internal class DeviceCallLogUpdates(
    private val context: Context,
) : CallLogUpdates {
    override fun rowsBetween(
        fromMs: Long,
        toMs: Long,
    ): List<LogRow> =
        logRowsFrom {
            context.contentResolver.query(
                Calls.CONTENT_URI,
                arrayOf(Calls._ID, Calls.NUMBER, Calls.DATE),
                "${Calls.DATE} BETWEEN ? AND ?",
                arrayOf(fromMs.toString(), toMs.toString()),
                null,
            )
        }

    override fun markMissed(ids: List<Long>): Int =
        changedRows {
            context.contentResolver.update(
                Calls.CONTENT_URI,
                ContentValues().apply {
                    put(Calls.TYPE, Calls.MISSED_TYPE)
                    put(Calls.NEW, 1)
                    put(Calls.IS_READ, 0)
                },
                "${Calls._ID} IN (${ids.joinToString(",")})",
                null,
            )
        }
}
