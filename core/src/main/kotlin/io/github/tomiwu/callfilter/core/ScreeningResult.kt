package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Option
import arrow.core.Some

/** What the screening of one call ended with: the decision, and the note for the call list. A ring has no note. */
data class ScreeningResult(
    val decision: CallDecision,
    val note: Option<ScreeningNote>,
)

/**
 * The note of [decision]. When the classifier made the decision, [assessment] gives the category, the
 * probability and the slots. The note never holds a transcript.
 */
fun screeningNoteOf(
    decision: CallDecision,
    assessment: Option<CallerAssessment>,
): Option<ScreeningNote> =
    decision.note.map { note -> note.copy(content = assessment.map { noteContentOf(decision, it) }) }

/** A result that is still unclear shows no category: the classifier was not sure. The slots stay. */
private fun noteContentOf(
    decision: CallDecision,
    assessment: CallerAssessment,
): NoteContent =
    (if (isUnclear(decision)) None else Some(assessment)).let { sure ->
        NoteContent(
            outcome = outcomeOf(decision),
            category = sure.map { it.category },
            confidence = sure.map { it.confidence },
            slots = assessment.slots,
            heard = None,
        )
    }

private fun isUnclear(decision: CallDecision): Boolean =
    decision == CallDecision.Pass(PassReason.Unclear) || decision == CallDecision.Drop(SalesCategory.Unclear)

private fun outcomeOf(decision: CallDecision): CallOutcome =
    when {
        decision == CallDecision.Pass(PassReason.Unclear) -> CallOutcome.UnclearPassed
        decision is CallDecision.Drop -> CallOutcome.Dropped
        else -> CallOutcome.Passed
    }
