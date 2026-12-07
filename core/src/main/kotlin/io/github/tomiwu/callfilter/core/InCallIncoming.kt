package io.github.tomiwu.callfilter.core

import arrow.core.Either

const val DEFAULT_REQUIRED_SILENCE_MS: Long = 2_000

/** Resolves the caller, runs call policy start, and performs the first control action. */
fun incomingCallStart(
    number: PhoneNumber,
    contacts: ContactsPort,
    requiredSilenceMs: Long,
    control: CallControlPort,
): Either<CallFilterError, CallPolicyState> =
    callPolicyStart(callerKind(number, contacts), requiredSilenceMs).map { step ->
        step.action.fold({}, { action -> performCallAction(action, control) })
        step.state
    }
