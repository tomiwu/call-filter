package io.github.tomiwu.callfilter.screening

import android.telecom.Call
import arrow.core.right
import io.github.tomiwu.callfilter.core.CallDecision
import io.github.tomiwu.callfilter.core.PassReason
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AnswerDelayFlowTest {
    private val listener = ScreeningListener { _, _, _ -> }

    private fun coordinator(deps: FakeDeps) = ScreeningCoordinator(deps, listener, DirectExecutor())

    @Test
    fun `an unknown call rings and the host handles it while the delay is set`() {
        val deps = FakeDeps(delayMs = 5_000)

        assertFalse(coordinator(deps).admit(FakeCall()))
    }

    @Test
    fun `the filter answers after the delay and screens the call`() {
        val deps = FakeDeps(delayMs = 5_000, result = { CallDecision.Pass(PassReason.Courier).right() })
        val call = FakeCall()

        coordinator(deps).admit(call)

        assertEquals(1, deps.sessions.single().screened)
        assertEquals(5_000, deps.nowMs)
        assertEquals(listOf(ScreeningState.Screening to "", ScreeningState.Passed to "courier"), call.reports)
    }

    @Test
    fun `the filter does not screen before the delay has passed`() {
        val deps = FakeDeps(delayMs = 5_000)
        val screenedAt = mutableListOf<Long>()
        deps.onSleep = { now -> if (deps.sessions.isNotEmpty()) screenedAt.add(now) }

        coordinator(deps).admit(FakeCall())

        assertTrue(screenedAt.isEmpty())
        assertEquals(1, deps.sessions.size)
        assertEquals(5_000, deps.nowMs)
    }

    @Test
    fun `the user answers during the delay so the call is not screened`() {
        val deps = FakeDeps(delayMs = 10_000)
        val call = FakeCall()
        deps.onSleep = { now -> if (now >= 3_000) call.state = Call.STATE_ACTIVE }

        coordinator(deps).admit(call)

        assertTrue(deps.sessions.isEmpty())
        assertEquals(0, call.answered)
        assertTrue(call.reports.isEmpty())
        assertEquals(3_000, deps.nowMs)
    }

    @Test
    fun `an answer that Telecom still shows as ringing stops the screening too`() {
        val deps = FakeDeps(delayMs = 10_000)
        val call = FakeCall()
        val coordinator = coordinator(deps)
        deps.onSleep = { now -> if (now >= 2_000) coordinator.answerRequested(call.key) }

        coordinator.admit(call)

        assertTrue(deps.sessions.isEmpty())
        assertEquals(2_000, deps.nowMs)
    }

    @Test
    fun `the user rejects during the delay so the call is not screened and has no note`() {
        val deps = FakeDeps(delayMs = 10_000)
        val call = FakeCall()
        val coordinator = coordinator(deps)
        deps.onSleep = { now -> if (now >= 4_000) call.state = Call.STATE_DISCONNECTED }

        coordinator.admit(call)
        coordinator.release(call.key)

        assertTrue(deps.sessions.isEmpty())
        assertTrue(call.reports.isEmpty())
        assertTrue(deps.saved.isEmpty())
        assertEquals(4_000, deps.nowMs)
    }

    @Test
    fun `the caller hangs up during the delay so the call is not screened and has no note`() {
        val deps = FakeDeps(delayMs = 10_000)
        val call = FakeCall()
        val coordinator = coordinator(deps)
        deps.onSleep = { now -> if (now >= 2_000) call.state = Call.STATE_DISCONNECTING }

        coordinator.admit(call)
        coordinator.release(call.key)

        assertTrue(deps.sessions.isEmpty())
        assertEquals(0, call.answered)
        assertTrue(call.reports.isEmpty())
        assertTrue(deps.saved.isEmpty())
        assertEquals(2_000, deps.nowMs)
    }

    @Test
    fun `a delay of zero takes the call at once with no sleep`() {
        val deps = FakeDeps(delayMs = 0)
        val call = FakeCall()

        assertTrue(coordinator(deps).admit(call))

        assertTrue(deps.sleeps.isEmpty())
        assertEquals(1, deps.sessions.single().screened)
    }

    @Test
    fun `a contact rings with no wait and no screening`() {
        val deps = FakeDeps(contactNumbers = setOf("+48111000001"), delayMs = 5_000)

        assertFalse(coordinator(deps).admit(FakeCall(handle = "+48111000001")))

        assertTrue(deps.sleeps.isEmpty())
        assertTrue(deps.sessions.isEmpty())
    }

    @Test
    fun `a failed wait leaves the call ringing`() {
        val deps = FakeDeps(delayMs = 5_000)
        deps.onSleep = { error("clock failed") }
        val call = FakeCall()

        assertFalse(coordinator(deps).admit(call))

        assertTrue(deps.sessions.isEmpty())
        assertEquals(0, call.answered)
    }

    @Test
    fun `a delayed call stays visible to the host while the filter screens it`() {
        val deps = FakeDeps(delayMs = 5_000)
        val queued = mutableListOf<Runnable>()
        val coordinator = ScreeningCoordinator(deps, listener, QueueingDelayExecutor(queued))
        val call = FakeCall()

        coordinator.admit(call)

        assertFalse(coordinator.silent.contains(call.key))
        assertTrue(queued.isNotEmpty())
        deps.onSleep = { assertFalse(coordinator.silent.contains(call.key)) }
        queued.forEach(Runnable::run)
        assertFalse(coordinator.silent.contains(call.key))
    }

    @Test
    fun `an immediate call is hidden from the host until its decision`() {
        val deps = FakeDeps()
        val queued = mutableListOf<Runnable>()
        val coordinator = ScreeningCoordinator(deps, listener, QueueingDelayExecutor(queued))
        val call = FakeCall()

        coordinator.admit(call)
        assertTrue(coordinator.silent.contains(call.key))
        queued.forEach(Runnable::run)

        assertFalse(coordinator.silent.contains(call.key))
    }

    @Test
    fun `a delayed call that leaves after the answer and before the decision reports Ended`() {
        val deps = FakeDeps(delayMs = 1_000)
        val call = FakeCall()
        val coordinator = coordinator(deps)
        deps.result = {
            coordinator.release(call.key)
            CallDecision.Ring.right()
        }

        coordinator.admit(call)

        assertEquals(listOf(ScreeningState.Screening to "", ScreeningState.Ended to ""), call.reports)
    }
}

private class QueueingDelayExecutor(
    private val queue: MutableList<Runnable>,
) : java.util.concurrent.AbstractExecutorService() {
    override fun execute(command: Runnable) {
        queue.add(command)
    }

    override fun shutdown() = Unit

    override fun shutdownNow(): MutableList<Runnable> = mutableListOf()

    override fun isShutdown(): Boolean = false

    override fun isTerminated(): Boolean = false

    override fun awaitTermination(
        timeout: Long,
        unit: java.util.concurrent.TimeUnit,
    ): Boolean = false
}
