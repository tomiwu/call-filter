package io.github.tomiwu.callfilter.core

import arrow.core.Either

/** Edge port to play the pre-recorded greeting on the device speaker. */
interface GreetingPlayerPort {
    fun start(): Either<CallFilterError, Unit>

    fun awaitFinished(): Either<CallFilterError, Unit>
}
