package io.github.tomiwu.callfilter.app.audio

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import io.github.tomiwu.callfilter.core.CallFilterError
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The wait for the end of one greeting. The player thread ends it with [completed] or [failed]. */
internal class FinishWait(
    private val timeoutMs: Long = FINISH_TIMEOUT_MS,
) {
    private val latch = CountDownLatch(1)

    @Volatile private var error: CallFilterError? = null

    fun completed() = latch.countDown()

    fun failed(cause: CallFilterError) {
        error = cause
        latch.countDown()
    }

    /** Blocks until the greeting ends, fails or [timeoutMs] passes. */
    fun await(): Either<CallFilterError, Unit> =
        latch.await(timeoutMs, TimeUnit.MILLISECONDS).let { completed ->
            val failure = error
            when {
                failure != null -> failure.left()
                completed -> Unit.right()
                else -> CallFilterError.GreetingFinishFailed("timed out after ${timeoutMs}ms").left()
            }
        }

    private companion object {
        const val FINISH_TIMEOUT_MS = 60_000L
    }
}
