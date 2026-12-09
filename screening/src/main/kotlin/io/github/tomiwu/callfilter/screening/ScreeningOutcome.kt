package io.github.tomiwu.callfilter.screening

import arrow.core.Either
import arrow.core.None
import arrow.core.Option
import arrow.core.Some
import io.github.tomiwu.callfilter.core.CallDecision
import io.github.tomiwu.callfilter.core.CallFilterError

/**
 * The final state for the host. A ring and an error give none.
 * A microphone failure gives HandedOver: the engine keeps the call up for the owner.
 */
internal fun finalUpdate(result: Either<CallFilterError, CallDecision>): Option<ScreeningUpdate> =
    result.fold({ error -> handOverUpdate(error) }, { decision -> decisionUpdate(decision) })

private fun handOverUpdate(error: CallFilterError): Option<ScreeningUpdate> =
    if (error is CallFilterError.MicrophoneUnavailable) Some(ScreeningUpdate(ScreeningState.HandedOver, "")) else None

private fun decisionUpdate(decision: CallDecision): Option<ScreeningUpdate> =
    when (decision) {
        is CallDecision.Pass -> Some(ScreeningUpdate(ScreeningState.Passed, decision.reason.label))
        is CallDecision.Drop -> Some(ScreeningUpdate(ScreeningState.Dropped, decision.category.label))
        else -> None
    }

/** The log detail of a result: a decision name or an error text. It never holds a number or a transcript. */
internal fun resultLine(result: Either<CallFilterError, CallDecision>): String =
    result.fold({ error -> "stopped: ${error.message}" }, { decision -> "decision ${decision.javaClass.simpleName}" })
