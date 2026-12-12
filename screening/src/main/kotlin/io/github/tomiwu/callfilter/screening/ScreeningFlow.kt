package io.github.tomiwu.callfilter.screening

import arrow.core.Either
import arrow.core.Option
import arrow.core.flatMap
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallDecision
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.PassThroughPort
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.ScreeningNote
import io.github.tomiwu.callfilter.core.catching

/**
 * Runs the blocking flow of one taken call and reports the result. It closes the session at the end.
 * The flow stops at once when the call ends while it runs.
 * It gives the note for the call list, or none when the call has no decision.
 * A pass hands the call to [passThrough], which returns when the phone rings for the owner.
 */
internal fun runScreening(
    deps: ScreeningDeps,
    call: ScreenedCall,
    number: PhoneNumber,
    entry: TakenCall,
    passThrough: PassThroughPort,
): Option<ScreeningNote> =
    entry.session.use { session ->
        logStep("screening", "started")
        call.report(ScreeningState.Screening, "")
        val result =
            untilCallEnds(call.registrar, { stopOnCallEnd(session) }) {
                catching("call screening") { session.screen(number, deps.contacts, entry.control, passThrough) }
            }.flatMap { inner -> inner }
        announce(call, result.map { it.decision }, entry.control.handedOver)
        noteOf(result, entry.control.handedOver)
    }

private fun announce(
    call: ScreenedCall,
    result: Either<CallFilterError, CallDecision>,
    handedOver: Boolean,
) {
    logStep("screening", resultLine(result))
    finalUpdate(result, handedOver).onSome { update -> call.report(update.state, update.reason) }
}

private fun stopOnCallEnd(session: ScreeningSession) {
    logStep("screening", "call ended: stop the greeting and the microphone reads")
    session.stopReads()
}
