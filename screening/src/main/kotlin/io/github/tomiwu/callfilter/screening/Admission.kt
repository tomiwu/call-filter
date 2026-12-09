package io.github.tomiwu.callfilter.screening

import arrow.core.Either
import arrow.core.flatMap
import arrow.core.left
import arrow.core.right
import io.github.tomiwu.callfilter.app.audio.CancellableGreeting
import io.github.tomiwu.callfilter.core.CallerKind
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.callerKind

/** An unknown caller and the greeting player that was checked for it. */
internal typealias Admitted = Pair<PhoneNumber, CancellableGreeting>

/**
 * Decides whether the engine takes an incoming call: the filter is on, the handle is a valid number,
 * the caller is not a contact, and a greeting exists. The Left value is the log detail of the reason to not take it.
 */
internal class Admission(
    private val deps: ScreeningDeps,
) {
    /** The caller must be unknown, the filter on, and a greeting ready. The Left value is the log detail. */
    fun eligible(call: ScreenedCall): Either<String, Admitted> =
        filterOn()
            .flatMap { numberOf(call) }
            .flatMap(::unknownCaller)
            .flatMap(::withGreeting)

    private fun filterOn(): Either<String, Unit> =
        if (deps.filterEnabled()) Unit.right() else "stopped: the filter is off, the call rings".left()

    private fun numberOf(call: ScreenedCall): Either<String, PhoneNumber> =
        dialHandleToPhoneNumber(call.handle).mapLeft { "stopped: invalid dial handle, the call keeps ringing" }

    private fun unknownCaller(number: PhoneNumber): Either<String, PhoneNumber> =
        when (callerKind(number, deps.contacts)) {
            CallerKind.Contact -> "decision Ring".left()
            is CallerKind.Unknown -> number.right()
        }

    private fun withGreeting(number: PhoneNumber): Either<String, Admitted> =
        deps.newGreeting().let { greeting ->
            greeting.check().map { number to greeting }.mapLeft { error -> "stopped: ${error.message}" }
        }
}
