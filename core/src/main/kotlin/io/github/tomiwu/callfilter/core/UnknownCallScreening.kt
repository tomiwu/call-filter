package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.flatMap
import arrow.core.right

/**
 * Runs one incoming call to its end: silence, then a robocall drop or the greeting,
 * then listen and classify, then a drop or a pass with a Telegram notice.
 * A contact only rings. Any error stops the flow and leaves the call connected: the app never drops on a failure.
 * The function blocks, so the caller must run it off the main thread.
 */
fun screenIncomingCall(
    number: PhoneNumber,
    contacts: ContactsPort,
    requiredSilenceMs: Long,
    ports: ScreeningPorts,
): Either<CallFilterError, CallDecision> =
    incomingCallStart(number, contacts, requiredSilenceMs, ports.control).flatMap { started ->
        when (started) {
            CallPolicyState.ContactRing -> CallDecision.Ring.right()
            else -> screenUnknown(number, started, ports)
        }
    }

private fun screenUnknown(
    number: PhoneNumber,
    state: CallPolicyState,
    ports: ScreeningPorts,
): Either<CallFilterError, CallDecision> =
    awaitSilenceAction(state, ports.timing).flatMap { action ->
        when (action) {
            is CallAction.Drop -> {
                performCallAction(action, ports.control)
                CallDecision.Drop(action.category).right()
            }

            else -> {
                greetListenAct(number, ports)
            }
        }
    }

private fun greetListenAct(
    number: PhoneNumber,
    ports: ScreeningPorts,
): Either<CallFilterError, CallDecision> =
    playGreeting(ports.greeting)
        .flatMap { listenForDecision(ports.stt) }
        .flatMap { decision -> actOnDecision(number, decision, ports) }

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
