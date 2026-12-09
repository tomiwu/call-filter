package io.github.tomiwu.callfilter.screening

import arrow.core.Either
import arrow.core.flatMap
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallDecision
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.catching

/**
 * Runs the blocking flow of one taken call and reports the result. It closes the session at the end.
 * The flow stops at once when the call ends while it runs.
 */
internal fun runScreening(
    deps: ScreeningDeps,
    call: ScreenedCall,
    number: PhoneNumber,
    entry: TakenCall,
) {
    logStep("screening", "started")
    call.report(ScreeningState.Screening, "")
    entry.session.use { session ->
        val result =
            untilCallEnds(call.registrar, { stopOnCallEnd(session) }) {
                catching("call screening") { session.screen(number, deps.contacts, entry.control) }
            }.flatMap { inner -> inner }
        announce(call, result, entry.control.handedOver)
    }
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
