package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.flatMap
import arrow.core.left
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
    awaitSilenceAction(state.also { ports.control.routeToSpeaker() }, ports).flatMap { action ->
        when (action) {
            is CallAction.Drop -> {
                CallDecision.Drop(action.category).right()
            }

            else -> {
                playGreeting(ports.greeting).flatMap { listenForDecision(ports.stt) }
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
    when (val next = nextSilenceState(state, ports, deadlineMs)) {
        is Either.Left -> next.value
        is Either.Right -> awaitSilenceActionBefore(next.value, ports, deadlineMs)
    }

/** One read. Left ends the loop with a result. Right is the state for the next read. */
private fun nextSilenceState(
    state: CallPolicyState,
    ports: ScreeningPorts,
    deadlineMs: Long,
): Either<Either<CallFilterError, CallAction>, CallPolicyState> =
    readSilenceStep(state, ports.timing).fold(
        { error -> Either.Left(error.left()) },
        { step ->
            step.action.fold(
                { stateBefore(step.state, ports.clock, deadlineMs) },
                { action -> Either.Left(action.right()) },
            )
        },
    )

private fun stateBefore(
    state: CallPolicyState,
    clock: ElapsedClockPort,
    deadlineMs: Long,
): Either<Either<CallFilterError, CallAction>, CallPolicyState> =
    when {
        clock.nowMs() > deadlineMs -> Either.Left(CallFilterError.SilenceWindowTimedOut(SILENCE_WINDOW_LIMIT_MS).left())
        else -> Either.Right(state)
    }

private fun readSilenceStep(
    state: CallPolicyState,
    timing: PostAnswerTimingPort,
): Either<CallFilterError, CallPolicyStepResult> =
    timing.nextEvent().flatMap { event -> callPolicyStep(state, CallPolicyEvent.Silence(event)) }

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
