package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Option

/** What the engine did with an unknown caller. The name of each entry is the stored value. */
enum class NoteDecision(
    val word: String,
) {
    Pass("pass"),
    Dropped("dropped"),
    NotScreened("not screened"),
}

/**
 * The one short line for a call in the call list. It is made from the decision only.
 * [reasonLabel] is a fixed label such as "courier". It is never a word of the caller (ADR 0003).
 * [content] holds the category and the slots of the classifier (ADR 0008). A decision that no classifier made
 * (a robocall drop, a call that no greeting could answer) has none.
 */
data class ScreeningNote(
    val decision: NoteDecision,
    val reasonLabel: String,
    val content: Option<NoteContent> = None,
) {
    /** True when the engine dropped the call. */
    fun isDropped(): Boolean = decision == NoteDecision.Dropped
}

/**
 * The note with the outcome that the pass-through ended with ("Answered by you", "Declined by you", "No answer",
 * "Caller left"). A note with no content (no classifier made it) keeps its fixed line.
 */
fun ScreeningNote.withOutcome(outcome: CallOutcome): ScreeningNote =
    copy(content = content.map { shown -> shown.copy(outcome = outcome) })

/** The note of a call that the engine did not screen because no greeting was imported. */
val NO_GREETING_NOTE: ScreeningNote = ScreeningNote(NoteDecision.NotScreened, "No greeting imported")

/**
 * The line of the call list. A note of the classifier gives its row (`Passed · Courier · DPD`, see [noteRow]).
 * Another note gives a fixed line, for example "Unknown caller: courier (pass)" or
 * "No greeting imported: not screened".
 */
fun screeningNoteText(note: ScreeningNote): String = note.content.fold({ fixedNoteText(note) }, ::noteRow)

private fun fixedNoteText(note: ScreeningNote): String =
    when (note.decision) {
        NoteDecision.NotScreened -> "${note.reasonLabel}: ${note.decision.word}"
        else -> "Unknown caller: ${note.reasonLabel} (${note.decision.word})"
    }

/** The decision that a stored name stands for. A name that no entry has gives none. */
fun noteDecisionOf(name: String): Option<NoteDecision> =
    Option.fromNullable(NoteDecision.entries.firstOrNull { decision -> decision.name == name })
