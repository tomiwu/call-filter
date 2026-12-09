package io.github.tomiwu.callfilter.core

import arrow.core.Option

/** The direction of a call as the call list shows it. [code] is the stable text for the debug provider. */
enum class CallDirection(
    val code: String,
    val label: String,
) {
    Incoming("incoming", "Incoming"),
    Outgoing("outgoing", "Outgoing"),
    Missed("missed", "Missed"),

    /** A call that the engine ended. It shows once, with its note, and not as a plain missed call. */
    DroppedByFilter("dropped_by_filter", "Dropped by filter"),
    Other("other", "Other"),
}

// The values of android.provider.CallLog.Calls.TYPE. :core has no Android types.
private const val TYPE_INCOMING = 1
private const val TYPE_OUTGOING = 2
private const val TYPE_MISSED = 3
private const val TYPE_REJECTED = 5

private val PLAIN_DIRECTIONS: Map<Int, CallDirection> =
    mapOf(
        TYPE_INCOMING to CallDirection.Incoming,
        TYPE_OUTGOING to CallDirection.Outgoing,
        TYPE_MISSED to CallDirection.Missed,
    )

/** The log types of a call that the engine can drop. An outgoing call is never one of them. */
private val DROPPABLE_TYPES: Set<Int> = setOf(TYPE_INCOMING, TYPE_MISSED, TYPE_REJECTED)

/** The direction of a call-log row of [logType], with its note when it has one. */
fun callDirection(
    logType: Int,
    note: Option<ScreeningNote>,
): CallDirection = if (droppedByFilter(logType, note)) CallDirection.DroppedByFilter else plainDirection(logType)

private fun plainDirection(logType: Int): CallDirection = PLAIN_DIRECTIONS.getOrElse(logType) { CallDirection.Other }

private fun droppedByFilter(
    logType: Int,
    note: Option<ScreeningNote>,
): Boolean = logType in DROPPABLE_TYPES && note.isSome(ScreeningNote::isDropped)

/** A row of the system call log. [type] is the `CallLog.Calls.TYPE` value. */
data class CallLogRow(
    val type: Int,
    val number: String,
    val startedAtMs: Long,
    val durationSeconds: Int,
)

/** A call-log row with its direction and note text. [note] is empty when the call has no note. */
data class CallListEntry(
    val direction: CallDirection,
    val number: String,
    val startedAtMs: Long,
    val durationSeconds: Int,
    val note: String,
)

/** Joins one call-log row with its note. */
fun listEntry(
    row: CallLogRow,
    notes: List<StoredNote>,
): CallListEntry =
    matchNote(CallLogKey(row.number, row.startedAtMs), notes).let { note ->
        CallListEntry(
            callDirection(row.type, note),
            row.number,
            row.startedAtMs,
            row.durationSeconds,
            note.fold({ "" }, ::screeningNoteText),
        )
    }
