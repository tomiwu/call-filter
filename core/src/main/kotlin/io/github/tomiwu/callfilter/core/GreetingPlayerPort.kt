package io.github.tomiwu.callfilter.core

import arrow.core.Either

/** Edge port to play the pre-recorded greeting on the device speaker. */
interface GreetingPlayerPort {
    /** Tells whether a greeting can play. The flow checks this before it answers an unknown call. */
    fun check(): Either<CallFilterError, Unit>

    fun start(): Either<CallFilterError, Unit>

    fun awaitFinished(): Either<CallFilterError, Unit>
}
