package io.github.tomiwu.callfilter.screening

import android.telecom.Call
import arrow.core.left
import arrow.core.right
import io.github.tomiwu.callfilter.core.CallDecision
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.PassReason
import io.github.tomiwu.callfilter.core.SalesCategory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScreeningCoordinatorTest {
    private val listener = ScreeningListener { _, _, _ -> }

    private fun coordinator(deps: FakeDeps) = ScreeningCoordinator(deps, listener, DirectExecutor())

    @Test
    fun `an outgoing call is not taken`() {
        val deps = FakeDeps()
        val call = FakeCall(direction = Call.Details.DIRECTION_OUTGOING)

        assertFalse(coordinator(deps).admit(call))
        assertTrue(deps.sessions.isEmpty())
    }

    @Test
    fun `a call is not taken when the filter is off`() {
        val deps = FakeDeps(filterOn = false)

        assertFalse(coordinator(deps).admit(FakeCall()))
        assertTrue(deps.sessions.isEmpty())
    }

    @Test
    fun `a call without a valid handle is not taken`() {
        val deps = FakeDeps()

        assertFalse(coordinator(deps).admit(FakeCall(handle = "not a number")))
        assertFalse(coordinator(deps).admit(FakeCall(handle = null)))
        assertTrue(deps.sessions.isEmpty())
    }

    @Test
    fun `a contact is not taken`() {
        val deps = FakeDeps(contactNumbers = setOf("+48111000001"))

        assertFalse(coordinator(deps).admit(FakeCall(handle = "+48111000001")))
        assertTrue(deps.sessions.isEmpty())
    }

    @Test
    fun `an unknown caller is not taken when no greeting exists`() {
        val deps = FakeDeps(greetingCheck = NO_GREETING)

        assertFalse(coordinator(deps).admit(FakeCall()))
        assertTrue(deps.sessions.isEmpty())
    }

    @Test
    fun `an unknown caller with a greeting is taken and reports Screening first`() {
        val deps = FakeDeps()
        val call = FakeCall()

        assertTrue(coordinator(deps).admit(call))

        assertEquals(listOf(ScreeningState.Screening to ""), call.reports)
        assertEquals(1, deps.sessions.single().screened)
    }

    @Test
    fun `a pass decision reports Passed with the reason label`() {
        val deps = FakeDeps(result = { CallDecision.Pass(PassReason.Courier).right() })
        val call = FakeCall()

        coordinator(deps).admit(call)

        assertEquals(listOf(ScreeningState.Screening to "", ScreeningState.Passed to "courier"), call.reports)
    }

    @Test
    fun `a drop decision reports Dropped with the category label`() {
        val deps = FakeDeps(result = { CallDecision.Drop(SalesCategory.Finance).right() })
        val call = FakeCall()

        coordinator(deps).admit(call)

        assertEquals(listOf(ScreeningState.Screening to "", ScreeningState.Dropped to "finance"), call.reports)
    }

    @Test
    fun `a drop that the control handed over reports HandedOver`() {
        lateinit var deps: FakeDeps
        deps =
            FakeDeps(result = {
                deps.controls.single().handOverToOwner()
                CallDecision.Drop(SalesCategory.Finance).right()
            })
        val call = FakeCall()

        coordinator(deps).admit(call)

        assertEquals(listOf(ScreeningState.Screening to "", ScreeningState.HandedOver to ""), call.reports)
    }

    @Test
    fun `a failed screening reports no final state`() {
        val deps = FakeDeps(result = { CallFilterError.CallEnded.left() })
        val call = FakeCall()

        coordinator(deps).admit(call)

        assertEquals(listOf(ScreeningState.Screening to ""), call.reports)
    }

    @Test
    fun `an exception in the flow becomes an error value and the session is closed`() {
        val deps = FakeDeps(result = { error("boom") })
        val call = FakeCall()

        coordinator(deps).admit(call)

        assertEquals(1, deps.sessions.single().closed)
        assertEquals(listOf(ScreeningState.Screening to ""), call.reports)
    }

    @Test
    fun `the call end callback is registered for the flow and removed after it`() {
        val deps = FakeDeps()
        val call = FakeCall()

        coordinator(deps).admit(call)

        assertEquals(listOf("register", "unregister"), call.fakeRegistrar.events)
        assertEquals(1, deps.sessions.single().closed)
    }

    @Test
    fun `a call that leaves stops the reads and restores the call audio once`() {
        val deps = FakeDeps()
        val call = FakeCall()
        val coordinator = coordinator(deps)
        coordinator.admit(call)

        coordinator.release(call.key)
        coordinator.release(call.key)

        assertEquals(1, deps.sessions.single().stopped)
        assertEquals(1, deps.controls.single().restored)
    }

    @Test
    fun `a call that is not screened leaves with no effect`() {
        val deps = FakeDeps()

        coordinator(deps).release(Any())

        assertTrue(deps.controls.isEmpty())
    }

    @Test
    fun `a call that left before its turn is not screened`() {
        val deps = FakeDeps()
        val queued = mutableListOf<Runnable>()
        val coordinator = ScreeningCoordinator(deps, listener, QueueingExecutor(queued))
        val call = FakeCall()

        coordinator.admit(call)
        coordinator.release(call.key)
        queued.forEach(Runnable::run)

        assertEquals(0, deps.sessions.single().screened)
        assertEquals(listOf(ScreeningState.Ended to ""), call.reports)
    }

    @Test
    fun `a call waits for its decision from the take until the flow ends`() {
        val deps = FakeDeps()
        val queued = mutableListOf<Runnable>()
        val coordinator = ScreeningCoordinator(deps, listener, QueueingExecutor(queued))
        val call = FakeCall()

        coordinator.admit(call)
        assertTrue(coordinator.pending.contains(call.key))
        queued.forEach(Runnable::run)

        assertFalse(coordinator.pending.contains(call.key))
    }

    @Test
    fun `a call that leaves before the decision reports Ended once`() {
        val deps = FakeDeps()
        val queued = mutableListOf<Runnable>()
        val coordinator = ScreeningCoordinator(deps, listener, QueueingExecutor(queued))
        val call = FakeCall()
        coordinator.admit(call)

        coordinator.release(call.key)
        coordinator.release(call.key)

        assertEquals(listOf(ScreeningState.Ended to ""), call.reports)
        assertFalse(coordinator.pending.contains(call.key))
    }

    @Test
    fun `a call that leaves after the decision does not report Ended`() {
        val deps = FakeDeps(result = { CallDecision.Pass(PassReason.Courier).right() })
        val call = FakeCall()
        val coordinator = coordinator(deps)
        coordinator.admit(call)

        coordinator.release(call.key)

        assertEquals(listOf(ScreeningState.Screening to "", ScreeningState.Passed to "courier"), call.reports)
    }

    @Test
    fun `a microphone failure hands the call over to the owner`() {
        val deps = FakeDeps(result = { CallFilterError.MicrophoneUnavailable("no samples").left() })
        val call = FakeCall()

        coordinator(deps).admit(call)

        assertEquals(listOf(ScreeningState.Screening to "", ScreeningState.HandedOver to ""), call.reports)
    }

    @Test
    fun `the audio route is kept for the speaker check`() {
        val deps = FakeDeps()

        coordinator(deps).onAudioRoute(muted = false, route = 8)

        assertEquals(listOf(8), deps.routes)
    }

    @Test
    fun `close stops the worker thread`() {
        val executor = DirectExecutor()

        ScreeningCoordinator(FakeDeps(), listener, executor).close()

        assertTrue(executor.isShutdown)
    }
}

private class QueueingExecutor(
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
