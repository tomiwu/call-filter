package io.github.tomiwu.callfilter.screening

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import arrow.core.None
import arrow.core.Option
import arrow.core.Some
import io.github.tomiwu.callfilter.app.foldNullable
import io.github.tomiwu.callfilter.app.settings.ScreeningSettings
import io.github.tomiwu.callfilter.core.CallListEntry

/**
 * Debug builds only: a read-only view of the call list with its notes, for the test harness.
 * Rows: direction, number, started_at, duration, note. It has no insert, update or delete.
 * One command sets the ring delay for a test: `adb shell content call --uri content://<authority>/entries
 * --method answer_delay --arg 5`. The answer holds the delay that is now stored. It is no other write path.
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

    override fun call(
        method: String,
        arg: String?,
        extras: Bundle?,
    ): Bundle? = answerDelayReply(context, method, arg).fold({ null }) { seconds -> replyBundle(seconds) }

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

internal const val METHOD_ANSWER_DELAY = "answer_delay"
internal const val KEY_ANSWER_DELAY_S = "answer_delay_s"

private fun replyBundle(seconds: Int): Bundle = Bundle().also { reply -> reply.putInt(KEY_ANSWER_DELAY_S, seconds) }

/** The seconds that a request asks for. None for another method or for an argument that is not a whole number. */
internal fun answerDelayRequest(
    method: String,
    arg: String?,
): Option<Int> =
    when {
        method != METHOD_ANSWER_DELAY -> None
        else -> Option.fromNullable(arg?.toIntOrNull())
    }

/** Stores the delay of a valid request. It gives the stored value (kept inside 0 to 30), or none. */
internal fun answerDelayReply(
    context: Context?,
    method: String,
    arg: String?,
): Option<Int> =
    answerDelayRequest(method, arg).flatMap { seconds ->
        context.foldNullable({ None }) { host -> Some(storeDelay(host, seconds)) }
    }

private fun storeDelay(
    host: Context,
    seconds: Int,
): Int =
    ScreeningSettings(host).let { settings ->
        settings.setAnswerDelaySeconds(seconds)
        settings.answerDelaySeconds()
    }
