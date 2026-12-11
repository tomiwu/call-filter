package io.github.tomiwu.callfilter.screening

import arrow.core.None
import arrow.core.Some
import arrow.core.left
import arrow.core.right
import io.github.tomiwu.callfilter.core.CallDecision
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.CallLogKey
import io.github.tomiwu.callfilter.core.CallOutcome
import io.github.tomiwu.callfilter.core.CallerCategory
import io.github.tomiwu.callfilter.core.NO_GREETING_NOTE
import io.github.tomiwu.callfilter.core.NoteContent
import io.github.tomiwu.callfilter.core.NoteDecision
import io.github.tomiwu.callfilter.core.NoteSlots
import io.github.tomiwu.callfilter.core.PassReason
import io.github.tomiwu.callfilter.core.SalesCategory
import io.github.tomiwu.callfilter.core.ScreeningNote
import io.github.tomiwu.callfilter.core.StoredNote
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

class ScreeningNoteSavingTest {
    private val listener = ScreeningListener { _, _, _ -> }
    private val number = "+48111000004"

    private fun coordinator(deps: FakeDeps) = ScreeningCoordinator(deps, listener, DirectExecutor())

    private fun stored(note: ScreeningNote) = StoredNote(CallLogKey(number, FAKE_CALL_START_MS), note)

    @Test
    fun `a dropped call is saved when the call is removed`() {
        val deps = FakeDeps(result = { CallDecision.Drop(SalesCategory.Finance).right() })
        val call = FakeCall(handle = number)
        val coordinator = coordinator(deps)
        coordinator.admit(call)
        assertTrue(deps.saved.isEmpty())

        coordinator.release(call.key)

        assertEquals(listOf(stored(ScreeningNote(NoteDecision.Dropped, "finance offer"))), deps.saved)
    }

    @Test
    fun `a passed call is saved once even when the call is removed twice`() {
        val deps = FakeDeps(result = { CallDecision.Pass(PassReason.Courier).right() })
        val call = FakeCall(handle = number)
        val coordinator = coordinator(deps)
        coordinator.admit(call)

        coordinator.release(call.key)
        coordinator.release(call.key)

        assertEquals(listOf(stored(ScreeningNote(NoteDecision.Pass, "courier"))), deps.saved)
    }

    @Test
    fun `an unclear call is saved with the unclear label`() {
        val deps = FakeDeps(result = { CallDecision.Drop(SalesCategory.Unclear).right() })
        val call = FakeCall(handle = number)
        val coordinator = coordinator(deps)
        coordinator.admit(call)

        coordinator.release(call.key)

        assertEquals(listOf(stored(ScreeningNote(NoteDecision.Dropped, "unclear after 10 s"))), deps.saved)
    }

    @Test
    fun `an unknown caller with no greeting is saved as not screened`() {
        val deps = FakeDeps(greetingCheck = NO_GREETING)
        val call = FakeCall(handle = number)
        val coordinator = coordinator(deps)
        coordinator.admit(call)
        assertTrue(deps.saved.isEmpty())

        coordinator.release(call.key)

        assertEquals(listOf(stored(NO_GREETING_NOTE)), deps.saved)
    }

    @Test
    fun `a contact, a call with the filter off and an outgoing call have no note`() {
        val contact = FakeDeps(contactNumbers = setOf(number))
        val off = FakeDeps(filterOn = false, greetingCheck = NO_GREETING)
        val outgoing = FakeDeps(greetingCheck = NO_GREETING)
        val call = FakeCall(handle = number)
        val outCall = FakeCall(direction = android.telecom.Call.Details.DIRECTION_OUTGOING, handle = number)

        coordinator(contact).also { it.admit(call) }.release(call.key)
        coordinator(off).also { it.admit(call) }.release(call.key)
        coordinator(outgoing).also { it.admit(outCall) }.release(outCall.key)

        assertTrue(contact.saved.isEmpty() && off.saved.isEmpty() && outgoing.saved.isEmpty())
    }

    @Test
    fun `a failed or handed over screening has no note`() {
        val failed = FakeDeps(result = { CallFilterError.CallEnded.left() })
        val mic = FakeDeps(result = { CallFilterError.MicrophoneUnavailable("none").left() })
        val first = FakeCall(handle = number)
        val second = FakeCall(handle = number)

        coordinator(failed).also { it.admit(first) }.release(first.key)
        coordinator(mic).also { it.admit(second) }.release(second.key)

        assertTrue(failed.saved.isEmpty() && mic.saved.isEmpty())
    }

    @Test
    fun `a call that left before its turn has no note`() {
        val deps = FakeDeps(result = { CallDecision.Drop(SalesCategory.Sales).right() })
        val queued = mutableListOf<Runnable>()
        val coordinator = ScreeningCoordinator(deps, listener, Queueing(queued))
        val call = FakeCall(handle = number)
        coordinator.admit(call)

        coordinator.release(call.key)
        assertTrue(deps.saved.isEmpty())
        queued.forEach(Runnable::run)

        assertTrue(deps.saved.isEmpty())
    }

    @Test
    fun `a decision that comes after the removal is saved at once`() {
        lateinit var coordinator: ScreeningCoordinator
        lateinit var call: FakeCall
        lateinit var deps: FakeDeps
        deps =
            FakeDeps(result = {
                coordinator.release(call.key)
                CallDecision.Drop(SalesCategory.Sales).right()
            })
        coordinator = coordinator(deps)
        call = FakeCall(handle = number)

        coordinator.admit(call)

        assertEquals(listOf(stored(ScreeningNote(NoteDecision.Dropped, "sales offer"))), deps.saved)
    }

    @Test
    fun `a failed save does not stop the removal`() {
        val deps = FakeDeps(result = { CallDecision.Pass(PassReason.KnowsMe).right() }, saveFails = true)
        val call = FakeCall(handle = number)
        val coordinator = coordinator(deps)
        coordinator.admit(call)

        coordinator.release(call.key)

        assertEquals(1, deps.controls.single().restored)
    }

    @Test
    fun `the category and the slots of the classifier go to the note store`() {
        val content =
            NoteContent(
                CallOutcome.Passed,
                Some(CallerCategory.Courier),
                Some(0.91),
                NoteSlots.EMPTY.copy(company = Some("DPD")),
                None,
            )
        val note = ScreeningNote(NoteDecision.Pass, "courier", Some(content))
        val deps = FakeDeps(result = { CallDecision.Pass(PassReason.Courier).right() })
        deps.noteFor = { Some(note) }
        val call = FakeCall(handle = number)
        val coordinator = coordinator(deps)
        coordinator.admit(call)

        coordinator.release(call.key)

        assertEquals(listOf(stored(note)), deps.saved)
    }
}

private class Queueing(
    private val queue: MutableList<Runnable>,
) : AbstractExecutorService() {
    override fun execute(command: Runnable) {
        queue.add(command)
    }

    override fun shutdown() = Unit

    override fun shutdownNow(): MutableList<Runnable> = mutableListOf()

    override fun isShutdown(): Boolean = false

    override fun isTerminated(): Boolean = false

    override fun awaitTermination(
        timeout: Long,
        unit: TimeUnit,
    ): Boolean = false
}
