package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.Option
import arrow.core.flatMap
import arrow.core.right

/** A decision, and what the listen heard when the classifier made it. A robocall drop has none. */
internal data class Decided(
    val decision: CallDecision,
    val heard: Option<Heard>,
)

internal fun actOnDecision(
    number: PhoneNumber,
    decided: Decided,
    ports: ScreeningPorts,
): Either<CallFilterError, ScreeningResult> =
    decided.decision.let { decision ->
        logTiming(decided, ports)
        performScreeningAction(decision.action, ports.control)
        ScreeningResult(decision, screeningNoteOf(decision, decided.heard.map { it.assessment })).let { result ->
            when (val action = decision.action) {
                is CallAction.Pass -> passThrough(number, action, result, ports)
                else -> result.right()
            }
        }
    }

/** Logs the timing line: from the result that decided to this call of the action. A robocall drop has none. */
private fun logTiming(
    decided: Decided,
    ports: ScreeningPorts,
) = decided.heard.onSome { heard ->
    ports.timingLog.line(decisionTimingLine(ports.clock.nowMs() - heard.atMs, heard.early, heard.assessment))
}

/**
 * A pass: the call stays up and rings for the owner ([PassThroughPort.begin] returns when the ring has started).
 * The Telegram text goes after that, so a slow network cannot delay the ring. A failed start ends the call
 * (the edge has muted it), so no text goes out.
 */
private fun passThrough(
    number: PhoneNumber,
    action: CallAction.Pass,
    result: ScreeningResult,
    ports: ScreeningPorts,
): Either<CallFilterError, ScreeningResult> =
    ports.passThrough
        .begin(result.note)
        .flatMap { notifyPass(number, action.reason, ports.notifier) }
        .map { result }
