package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.None
import arrow.core.Option
import arrow.core.Some
import arrow.core.flatMap
import arrow.core.left
import arrow.core.right

/**
 * Runs one incoming call to its end: silence, then a robocall drop or the greeting,
 * then listen and classify, then a drop or a pass with a Telegram notice.
 * A contact only rings. An unknown call is answered only when a greeting can play.
 * An unknown call is also answered only when the microphone is open: the check runs before the answer,
 * because Android refuses a new capture start once the call is active.
 * An error before the answer leaves the call ringing. An error after the answer and before a decision
 * mutes the microphone and ends the call: the app never leaves an open line to the room.
 * The one exception is a microphone failure after the answer: the call stays connected for the owner, unmuted.
 * An error after a decision (for example a failed Telegram send) keeps the call as the decision says.
 * The decision comes from the streaming loop of [listenForDecision]. The timing line of the decision goes to
 * [ScreeningPorts.timingLog] before the action runs. The result holds the note with the category and the slots.
 * The function blocks, so the caller must run it off the main thread.
 */
fun screenIncomingCall(
    number: PhoneNumber,
    contacts: ContactsPort,
    requiredSilenceMs: Long,
    ports: ScreeningPorts,
    unclearSetting: UnclearSetting = UnclearSetting.Pass,
): Either<CallFilterError, ScreeningResult> =
    readyToAnswer(callerKind(number, contacts), ports)
        .flatMap { incomingCallStart(number, contacts, requiredSilenceMs, ports.control) }
        .flatMap { started ->
            when (started) {
                CallPolicyState.ContactRing -> {
                    ScreeningResult(CallDecision.Ring, None).right()
                }

                else -> {
                    ports.stt.preloadModel().flatMap {
                        val outcome = screenUnknown(number, started, ports, unclearSetting)
                        val stopped = ports.stt.stop()
                        outcome.flatMap { decision -> stopped.map { decision } }
                    }
                }
            }
        }

private fun readyToAnswer(
    kind: CallerKind,
    ports: ScreeningPorts,
): Either<CallFilterError, Unit> =
    when (kind) {
        CallerKind.Contact -> Unit.right()
        is CallerKind.Unknown -> ports.greeting.check().flatMap { ports.microphone.check() }
    }

private fun screenUnknown(
    number: PhoneNumber,
    state: CallPolicyState,
    ports: ScreeningPorts,
    unclearSetting: UnclearSetting,
): Either<CallFilterError, ScreeningResult> =
    decideUnknown(state, ports, unclearSetting)
        .onLeft { error -> endFailedScreening(error, ports.control) }
        .flatMap { decided -> actOnDecision(number, decided, ports) }

private fun decideUnknown(
    state: CallPolicyState,
    ports: ScreeningPorts,
    unclearSetting: UnclearSetting,
): Either<CallFilterError, Decided> =
    awaitSilenceAction(state.also { ports.control.routeToSpeaker() }, ports).flatMap { action ->
        when (action) {
            is CallAction.Drop -> {
                Decided(CallDecision.Drop(action.category), None).right()
            }

            else -> {
                playGreetingOnSpeaker(ports.control, ports.greeting)
                    .flatMap { listenForDecision(ports, unclearSetting) }
                    .map { heard -> Decided(heard.step.toDecision(), Some(heard)) }
            }
        }
    }

/**
 * Reads timing events until the silence window resolves to an action: a robocall drop or the greeting.
 * The loop is iterative, so the number of reads cannot overflow the stack.
 * It stops with [CallFilterError.SilenceWindowTimedOut] when the window runs past [SILENCE_WINDOW_LIMIT_MS].
 */
private fun awaitSilenceAction(
    state: CallPolicyState,
    ports: ScreeningPorts,
): Either<CallFilterError, CallAction> =
    awaitSilenceActionBefore(state, ports, ports.clock.nowMs() + SILENCE_WINDOW_LIMIT_MS)

private tailrec fun awaitSilenceActionBefore(
    state: CallPolicyState,
    ports: ScreeningPorts,
    deadlineMs: Long,
): Either<CallFilterError, CallAction> =
    when (val next = silenceLoopStep(state, ports, deadlineMs)) {
        is SilenceLoopStep.Done -> next.result
        is SilenceLoopStep.Continue -> awaitSilenceActionBefore(next.state, ports, deadlineMs)
    }

private val timedOut = CallFilterError.SilenceWindowTimedOut(SILENCE_WINDOW_LIMIT_MS)

private sealed interface SilenceLoopStep {
    data class Done(
        val result: Either<CallFilterError, CallAction>,
    ) : SilenceLoopStep

    data class Continue(
        val state: CallPolicyState,
    ) : SilenceLoopStep
}

private fun silenceLoopStep(
    state: CallPolicyState,
    ports: ScreeningPorts,
    deadlineMs: Long,
): SilenceLoopStep =
    readSilenceStep(state, ports.timing).fold(
        { error -> SilenceLoopStep.Done(error.left()) },
        { step ->
            step.action.fold(
                { continueBefore(step.state, ports, deadlineMs) },
                { action -> SilenceLoopStep.Done(action.right()) },
            )
        },
    )

private fun continueBefore(
    state: CallPolicyState,
    ports: ScreeningPorts,
    deadlineMs: Long,
): SilenceLoopStep =
    when {
        !ports.control.callLive() -> SilenceLoopStep.Done(CallFilterError.CallEnded.left())
        ports.clock.nowMs() > deadlineMs -> SilenceLoopStep.Done(timedOut.left())
        else -> SilenceLoopStep.Continue(state)
    }

private fun readSilenceStep(
    state: CallPolicyState,
    timing: PostAnswerTimingPort,
): Either<CallFilterError, CallPolicyStepResult> =
    timing.nextEvent().flatMap { event -> callPolicyStep(state, CallPolicyEvent.Silence(event)) }
