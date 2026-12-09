package io.github.tomiwu.callfilter.app.audio

import arrow.core.right
import io.github.tomiwu.callfilter.core.CallFilterError
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FinishWaitTest {
    @Test
    fun `a completed greeting ends the wait`() {
        val wait = FinishWait(timeoutMs = 1_000).also { it.completed() }

        assertEquals(Unit.right(), wait.await())
    }

    @Test
    fun `a failed greeting gives its error`() {
        val wait = FinishWait(timeoutMs = 1_000).also { it.failed(CallFilterError.CallEnded) }

        assertEquals(CallFilterError.CallEnded, wait.await().leftOrNull())
    }

    @Test
    fun `no end within the time gives a timeout error`() {
        assertEquals(
            CallFilterError.GreetingFinishFailed("timed out after 5ms"),
            FinishWait(timeoutMs = 5).await().leftOrNull(),
        )
    }
}
