package io.github.tomiwu.callfilter.screening

import arrow.core.Either
import arrow.core.None
import arrow.core.Option
import arrow.core.Some
import io.github.tomiwu.callfilter.core.CallDecision
import io.github.tomiwu.callfilter.core.CallDirection
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.ScreeningNote
import io.github.tomiwu.callfilter.core.ScreeningResult
import io.github.tomiwu.callfilter.core.StoredNote

/**
 * The final state for the host. A ring and an error give none.
 * A microphone failure gives HandedOver: the engine keeps the call up for the owner.
 * A drop that the call control did not run (the call never connected) is [handedOver] and gives HandedOver too.
 */
internal fun finalUpdate(
    result: Either<CallFilterError, CallDecision>,
    handedOver: Boolean = false,
): Option<ScreeningUpdate> =
    result.fold({ error -> handOverUpdate(error) }, { decision -> decisionUpdate(decision, handedOver) })

private fun handOverUpdate(error: CallFilterError): Option<ScreeningUpdate> =
    if (error is CallFilterError.MicrophoneUnavailable) Some(ScreeningUpdate(ScreeningState.HandedOver, "")) else None

private fun decisionUpdate(
    decision: CallDecision,
    handedOver: Boolean,
): Option<ScreeningUpdate> =
    when (decision) {
        is CallDecision.Pass -> Some(ScreeningUpdate(ScreeningState.Passed, decision.reason.label))
        is CallDecision.Drop -> Some(dropUpdate(decision, handedOver))
        else -> None
    }

private fun dropUpdate(
    decision: CallDecision.Drop,
    handedOver: Boolean,
): ScreeningUpdate =
    if (handedOver) {
        ScreeningUpdate(ScreeningState.HandedOver, "")
    } else {
        ScreeningUpdate(ScreeningState.Dropped, decision.category.label)
    }

/** The log detail of a result: a decision name or an error text. It never holds a number or a transcript. */
internal fun resultLine(result: Either<CallFilterError, CallDecision>): String =
    result.fold({ error -> "stopped: ${error.message}" }, { decision -> "decision ${decision.javaClass.simpleName}" })

/**
 * The note for the call list: with the category and the slots when the classifier decided.
 * A call that the engine handed over, an error and a ring give none.
 */
internal fun noteOf(
    result: Either<CallFilterError, ScreeningResult>,
    handedOver: Boolean,
): Option<ScreeningNote> = if (handedOver) None else result.fold({ None }, { screened -> screened.note })

/** The log detail of a saved note: the direction and the decision. It never holds a number. */
internal fun savedLine(stored: StoredNote): String =
    "saved ${CallDirection.Incoming.code} ${stored.note.decision.word.replace(' ', '_')}"
