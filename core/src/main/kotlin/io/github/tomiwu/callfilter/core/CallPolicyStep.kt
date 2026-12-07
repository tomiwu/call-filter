package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.none
import arrow.core.right
import arrow.core.some

fun callPolicyStart(
    kind: CallerKind,
    requiredSilenceMs: Long,
): Either<CallFilterError, CallPolicyStepResult> =
    when (kind) {
        CallerKind.Contact -> {
            CallPolicyStepResult(CallPolicyState.ContactRing, CallAction.Ring.some()).right()
        }

        is CallerKind.Unknown -> {
            unknownPolicyStart(requiredSilenceMs)
        }
    }

private fun unknownPolicyStart(requiredSilenceMs: Long): Either<CallFilterError, CallPolicyStepResult> =
    when {
        requiredSilenceMs < SILENCE_WINDOW_MIN_MS || requiredSilenceMs > SILENCE_WINDOW_MAX_MS -> {
            CallFilterError
                .InvalidSilenceWindow(
                    "required silence $requiredSilenceMs ms outside $SILENCE_WINDOW_MIN_MS..$SILENCE_WINDOW_MAX_MS",
                ).left()
        }

        else -> {
            CallPolicyStepResult(
                CallPolicyState.UnknownSilence(requiredSilenceMs, timingEvents = emptyList()),
                CallAction.Answer.some(),
            ).right()
        }
    }

fun callPolicyStep(
    state: CallPolicyState,
    event: CallPolicyEvent,
): Either<CallFilterError, CallPolicyStepResult> =
    when {
        state is CallPolicyState.UnknownSilence -> {
            unknownSilenceStep(state, event)
        }

        state is CallPolicyState.Classifying -> {
            classifyingStep(state, event)
        }

        else -> {
            localPolicyStep(state, event)
        }
    }

private fun localPolicyStep(
    state: CallPolicyState,
    event: CallPolicyEvent,
): Either<CallFilterError, CallPolicyStepResult> =
    when {
        state == CallPolicyState.ContactRing -> {
            CallPolicyStepResult(CallPolicyState.ContactRing, none()).right()
        }

        state == CallPolicyState.Finished -> {
            CallPolicyStepResult(CallPolicyState.Finished, none()).right()
        }

        else -> {
            greetingDoneStep(event)
        }
    }
