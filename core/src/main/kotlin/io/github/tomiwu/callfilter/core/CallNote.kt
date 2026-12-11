package io.github.tomiwu.callfilter.core

import arrow.core.Option
import arrow.core.getOrElse

/*
 * The call note of ADR 0008: one row for the call list and the lines of the detail screen.
 * The input is the outcome, the category and the slot values. It has no transcript, so none can leak.
 */

/** How the call ended. [text] is the first part of the row. */
enum class CallOutcome(
    val text: String,
) {
    Passed("Passed"),
    Dropped("Dropped"),
    UnclearPassed("Unclear, passed"),
    AnsweredByYou("Answered by you"),
    DeclinedByYou("Declined by you"),
    NoAnswer("No answer"),
    CallerLeft("Caller left"),
}

/** The outcome with this name (the enum name, as stored), or none. */
fun callOutcomeOf(name: String): Option<CallOutcome> =
    Option.fromNullable(CallOutcome.entries.firstOrNull { outcome -> outcome.name == name })

/** When the app listened: the time of day and the seconds of speech. */
data class HeardInfo(
    val hour: Int,
    val minute: Int,
    val seconds: Int,
)

/** Everything that a note shows. A field without a value is skipped. [confidence] runs from 0.0 to 1.0. */
data class NoteContent(
    val outcome: CallOutcome,
    val category: Option<CallerCategory>,
    val confidence: Option<Double>,
    val slots: NoteSlots,
    val heard: Option<HeardInfo>,
)

internal const val MAX_ROW_CHARS = 70
private const val SEPARATOR = " · "
private const val ELLIPSIS = "…"
private const val MIN_CUT_CHARS = 4

/**
 * The second line of the call list: `<Outcome> · <Category> · <Who> · <About>`. It has at most 70 characters.
 * Empty fields are skipped. A row that is too long loses its About part first, then its Who part, and the part
 * that is cut ends with an ellipsis.
 */
fun noteRow(content: NoteContent): String =
    limitSlots(content.slots).let { slots ->
        fitRow(
            fixed = listOf(content.outcome.text) + content.category.map { it.label }.toList(),
            cuttable = listOf(whoText(slots), aboutText(slots)).filter { it.isNotEmpty() },
        )
    }

private fun fitRow(
    fixed: List<String>,
    cuttable: List<String>,
): String =
    joinParts(fixed + cuttable).let { row ->
        if (row.length <= MAX_ROW_CHARS || cuttable.isEmpty()) row else cutLast(fixed, cuttable)
    }

/** Cuts the last part to the room that is left. When there is no room, the part goes away. */
private fun cutLast(
    fixed: List<String>,
    cuttable: List<String>,
): String =
    (MAX_ROW_CHARS - joinParts(fixed + cuttable.dropLast(1)).length - SEPARATOR.length).let { room ->
        if (room >= MIN_CUT_CHARS) {
            joinParts(fixed + cuttable.dropLast(1) + ellipsize(cuttable.last(), room))
        } else {
            fitRow(fixed, cuttable.dropLast(1))
        }
    }

private fun joinParts(parts: List<String>): String = parts.joinToString(SEPARATOR)

private fun ellipsize(
    text: String,
    maxChars: Int,
): String = text.take(maxChars - ELLIPSIS.length).trimEnd() + ELLIPSIS

internal fun whoText(slots: NoteSlots): String =
    slots.name.fold({ slots.company.getOrElse { "" } }) { name ->
        slots.company.fold({ name }) { company -> "$name ($company)" }
    }

internal fun aboutText(slots: NoteSlots): String =
    (slots.parcel.map { "parcel $it" }.toList() + slots.reason.toList()).joinToString(", ")
