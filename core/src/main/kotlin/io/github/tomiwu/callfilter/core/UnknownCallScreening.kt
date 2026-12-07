package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.flatMap
import arrow.core.right

/**
 * Runs one incoming call to its end: silence, then a robocall drop or the greeting,
 * then listen and classify, then a drop or a pass with a Telegram notice.
 * A contact only rings. An unknown call is answered only when a greeting can play.
 * An error before the answer leaves the call ringing. An error after the answer and before a decision
 * mutes the microphone and ends the call: the app never leaves an open line to the room.
 * An error after a decision (for example a failed Telegram send) keeps the call as the decision says.
 * The function blocks, so the caller must run it off the main thread.
 */
fun screenIncomingCall(
    number: PhoneNumber,
    contacts: ContactsPort,
    requiredSilenceMs: Long,
    ports: ScreeningPorts,
): Either<CallFilterError, CallDecision> =
    greetingReadyFor(callerKind(number, contacts), ports.greeting)
        .flatMap { incomingCallStart(number, contacts, requiredSilenceMs, ports.control) }
        .flatMap { started ->
            when (started) {
                CallPolicyState.ContactRing -> CallDecision.Ring.right()
                else -> screenUnknown(number, started, ports)
            }
        }

private fun greetingReadyFor(
    kind: CallerKind,
    greeting: GreetingPlayerPort,
): Either<CallFilterError, Unit> =
    when (kind) {
        CallerKind.Contact -> Unit.right()
        is CallerKind.Unknown -> greeting.check()
    }

private fun screenUnknown(
    number: PhoneNumber,
    state: CallPolicyState,
    ports: ScreeningPorts,
): Either<CallFilterError, CallDecision> =
    decideUnknown(state, ports)
        .onLeft { ports.control.abortScreening() }
        .flatMap { decision -> actOnDecision(number, decision, ports) }

private fun decideUnknown(
    state: CallPolicyState,
    ports: ScreeningPorts,
): Either<CallFilterError, CallDecision> =
    awaitSilenceAction(state.also { ports.control.routeToSpeaker() }, ports.timing).flatMap { action ->
        when (action) {
            is CallAction.Drop -> {
                CallDecision.Drop(action.category).right()
            }

            else -> {
                playGreeting(ports.greeting).flatMap { listenForDecision(ports.stt) }
            }
        }
    }

/** Reads timing events until the silence window resolves to an action: a robocall drop or the greeting. */
private fun awaitSilenceAction(
    state: CallPolicyState,
    timing: PostAnswerTimingPort,
): Either<CallFilterError, CallAction> =
    timing
        .nextEvent()
        .flatMap { event -> callPolicyStep(state, CallPolicyEvent.Silence(event)) }
        .flatMap { step -> step.action.fold({ awaitSilenceAction(step.state, timing) }, { it.right() }) }

private fun actOnDecision(
    number: PhoneNumber,
    decision: CallDecision,
    ports: ScreeningPorts,
): Either<CallFilterError, CallDecision> =
    decision.action.let { action ->
        performCallAction(action, ports.control)
        when (action) {
            is CallAction.Pass -> notifyPass(number, action.reason, ports.notifier).map { decision }
            else -> decision.right()
        }
    }
