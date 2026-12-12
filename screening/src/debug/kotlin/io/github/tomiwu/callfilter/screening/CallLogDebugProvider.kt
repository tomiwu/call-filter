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
 * --method answer_delay --arg 5`. The answer holds the delay that is now stored. The command `ring_time` does the same
 * for the ring time of a passed call (10 to 40 s). They are no other write path.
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
    ): Bundle? = debugCommandReply(context, method, arg).fold({ null }) { (key, seconds) -> replyBundle(key, seconds) }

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

internal const val METHOD_RING_TIME = "ring_time"
internal const val KEY_RING_TIME_S = "ring_time_s"

private fun replyBundle(
    key: String,
    seconds: Int,
): Bundle = Bundle().also { reply -> reply.putInt(key, seconds) }

/** The seconds that a request of [wanted] asks for. None for another method or an argument that is no whole number. */
private fun secondsRequest(
    wanted: String,
    method: String,
    arg: String?,
): Option<Int> =
    when {
        method != wanted -> None
        else -> Option.fromNullable(arg?.toIntOrNull())
    }

internal fun answerDelayRequest(
    method: String,
    arg: String?,
): Option<Int> = secondsRequest(METHOD_ANSWER_DELAY, method, arg)

internal fun ringTimeRequest(
    method: String,
    arg: String?,
): Option<Int> = secondsRequest(METHOD_RING_TIME, method, arg)

/** Stores the delay of a valid request. It gives the stored value (kept inside 0 to 30), or none. */
internal fun answerDelayReply(
    context: Context?,
    method: String,
    arg: String?,
): Option<Int> =
    answerDelayRequest(method, arg).flatMap { seconds ->
        context.foldNullable({ None }) { host -> Some(storeDelay(host, seconds)) }
    }

/** Stores the ring time of a valid request. It gives the stored value (kept inside 10 to 40), or none. */
internal fun ringTimeReply(
    context: Context?,
    method: String,
    arg: String?,
): Option<Int> =
    ringTimeRequest(method, arg).flatMap { seconds ->
        context.foldNullable({ None }) { host ->
            ScreeningSettings(host).let { settings ->
                settings.setRingTimeSeconds(seconds)
                Some(settings.ringTimeSeconds())
            }
        }
    }

/** The reply key and the stored seconds of a valid command (`answer_delay` or `ring_time`), or none. */
internal fun debugCommandReply(
    context: Context?,
    method: String,
    arg: String?,
): Option<Pair<String, Int>> =
    answerDelayReply(context, method, arg).map { seconds -> KEY_ANSWER_DELAY_S to seconds }.let { delay ->
        if (delay.isSome()) delay else ringTimeReply(context, method, arg).map { seconds -> KEY_RING_TIME_S to seconds }
    }

private fun storeDelay(
    host: Context,
    seconds: Int,
): Int =
    ScreeningSettings(host).let { settings ->
        settings.setAnswerDelaySeconds(seconds)
        settings.answerDelaySeconds()
    }
