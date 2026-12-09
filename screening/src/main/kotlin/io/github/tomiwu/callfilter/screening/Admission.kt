package io.github.tomiwu.callfilter.screening

import arrow.core.Either
import arrow.core.None
import arrow.core.Option
import arrow.core.Some
import arrow.core.flatMap
import arrow.core.left
import arrow.core.right
import io.github.tomiwu.callfilter.app.audio.CancellableGreeting
import io.github.tomiwu.callfilter.core.CallerKind
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.callerKind

/** An unknown caller and the greeting player that was checked for it. */
internal data class Admitted(
    val number: PhoneNumber,
    val greeting: CancellableGreeting,
)

/**
 * Why the engine does not take a call. [detail] is the log text. [noGreetingFor] holds the number of an unknown caller
 * that the engine did not screen because no greeting exists: the call list says so in its note.
 */
internal data class NotTaken(
    val detail: String,
    val noGreetingFor: Option<PhoneNumber> = None,
)

/**
 * Decides whether the engine takes an incoming call: the filter is on, the handle is a valid number,
 * the caller is not a contact, and a greeting exists. The Left value tells why the engine does not take the call.
 */
internal class Admission(
    private val deps: ScreeningDeps,
) {
    fun eligible(call: ScreenedCall): Either<NotTaken, Admitted> =
        filterOn()
            .flatMap { numberOf(call) }
            .flatMap(::unknownCaller)
            .flatMap(::withGreeting)

    private fun filterOn(): Either<NotTaken, Unit> =
        if (deps.filterEnabled()) Unit.right() else NotTaken("stopped: the filter is off, the call rings").left()

    private fun numberOf(call: ScreenedCall): Either<NotTaken, PhoneNumber> =
        dialHandleToPhoneNumber(call.handle).mapLeft {
            NotTaken("stopped: invalid dial handle, the call keeps ringing")
        }

    private fun unknownCaller(number: PhoneNumber): Either<NotTaken, PhoneNumber> =
        when (callerKind(number, deps.contacts)) {
            CallerKind.Contact -> NotTaken("decision Ring").left()
            is CallerKind.Unknown -> number.right()
        }

    private fun withGreeting(number: PhoneNumber): Either<NotTaken, Admitted> =
        deps.newGreeting().let { greeting ->
            greeting
                .check()
                .map { Admitted(number, greeting) }
                .mapLeft { error -> NotTaken("stopped: ${error.message}", Some(number)) }
        }
}
