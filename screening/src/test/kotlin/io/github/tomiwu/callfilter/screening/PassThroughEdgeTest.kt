package io.github.tomiwu.callfilter.screening

import arrow.core.None
import arrow.core.Some
import arrow.core.right
import io.github.tomiwu.callfilter.core.CallDecision
import io.github.tomiwu.callfilter.core.CallLogKey
import io.github.tomiwu.callfilter.core.CallOutcome
import io.github.tomiwu.callfilter.core.CallerCategory
import io.github.tomiwu.callfilter.core.NoteContent
import io.github.tomiwu.callfilter.core.NoteDecision
import io.github.tomiwu.callfilter.core.NoteSlots
import io.github.tomiwu.callfilter.core.PassEvent
import io.github.tomiwu.callfilter.core.PassReason
import io.github.tomiwu.callfilter.core.PassState
import io.github.tomiwu.callfilter.core.RingerMode
import io.github.tomiwu.callfilter.core.ScreeningNote
import io.github.tomiwu.callfilter.core.StoredNote
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private const val NUMBER = "+48111000004"

private fun passedNote(): ScreeningNote =
    ScreeningNote(
        NoteDecision.Pass,
        "courier",
        Some(NoteContent(CallOutcome.Passed, Some(CallerCategory.Courier), Some(0.9), NoteSlots.EMPTY, None)),
    )

class PendingNotesOutcomeTest {
    private val deps = FakeDeps()
    private val notes = PendingNotes(deps)
    private val call = FakeCall(handle = NUMBER)
    private val key = CallLogKey(NUMBER, FAKE_CALL_START_MS)

    private fun savedOutcomes() = deps.saved.map { stored -> stored.note.content.map { it.outcome } }

    @Test
    fun `each end of the pass-through sets the outcome of the saved note`() {
        listOf(
            PassState.Answered to CallOutcome.AnsweredByYou,
            PassState.Declined to CallOutcome.DeclinedByYou,
            PassState.TimedOut to CallOutcome.NoAnswer,
            PassState.CallerLeft to CallOutcome.CallerLeft,
        ).forEach { (state, outcome) ->
            deps.saved.clear()
            notes.keep(
                call,
                io.github.tomiwu.callfilter.core
                    .PhoneNumber(NUMBER),
                passedNote(),
            )

            notes.passEnded(call.key, state)
            notes.save(call.key)

            assertEquals(listOf(Some(outcome)), savedOutcomes())
        }
    }

    @Test
    fun `the outcome counts when the pass-through ends before the note is kept`() {
        notes.passEnded(call.key, PassState.CallerLeft)
        notes.save(call.key)
        assertTrue(deps.saved.isEmpty())

        notes.keep(
            call,
            io.github.tomiwu.callfilter.core
                .PhoneNumber(NUMBER),
            passedNote(),
        )
        notes.save(call.key)

        assertEquals(listOf(Some(CallOutcome.CallerLeft)), savedOutcomes())
    }

    @Test
    fun `a failed pass-through keeps the outcome of the classifier`() {
        notes.keep(
            call,
            io.github.tomiwu.callfilter.core
                .PhoneNumber(NUMBER),
            passedNote(),
        )

        notes.passEnded(call.key, PassState.Failed)
        notes.save(call.key)

        assertEquals(listOf(Some(CallOutcome.Passed)), savedOutcomes())
        assertTrue(deps.missed.isEmpty())
    }

    @Test
    fun `a note with no pass-through is saved as it is`() {
        notes.keep(
            call,
            io.github.tomiwu.callfilter.core
                .PhoneNumber(NUMBER),
            passedNote(),
        )

        notes.save(call.key)

        assertEquals(listOf(StoredNote(key, passedNote())), deps.saved)
        assertTrue(deps.missed.isEmpty())
    }

    @Test
    fun `only a caller who left is marked missed in the system call log`() {
        listOf(PassState.Answered, PassState.Declined, PassState.TimedOut).forEach { state ->
            notes.keep(
                call,
                io.github.tomiwu.callfilter.core
                    .PhoneNumber(NUMBER),
                passedNote(),
            )
            notes.passEnded(call.key, state)
            notes.save(call.key)
        }
        assertTrue(deps.missed.isEmpty())

        notes.keep(
            call,
            io.github.tomiwu.callfilter.core
                .PhoneNumber(NUMBER),
            passedNote(),
        )
        notes.passEnded(call.key, PassState.CallerLeft)
        notes.save(call.key)

        assertEquals(listOf(key), deps.missed)
    }
}

class PassThroughCoordinatorTest {
    private val listener = ScreeningListener { _, _, _ -> }

    private fun passingDeps() =
        FakeDeps(
            result = { CallDecision.Pass(PassReason.Courier).right() },
            noteFor = { decision ->
                decision.note.map { note ->
                    note.copy(content = Some(passedNote().content.getOrNull()!!))
                }
            },
        ).also { deps -> deps.beginPass = true }

    @Test
    fun `a passed call rings, stays hidden from the host and gets the note of the ring`() {
        val deps = passingDeps()
        val call = FakeCall(handle = NUMBER)
        val coordinator = ScreeningCoordinator(deps, listener, DirectExecutor())

        coordinator.admit(call)

        assertTrue(call.reports.any { (state, _) -> state == ScreeningState.RingingForOwner })
        assertTrue(coordinator.isScreeningKey(call.key), "the host shows nothing while the phone rings for the owner")
        assertEquals(listOf(RING_MS), deps.timer.delays)
        coordinator.release(call.key)
    }

    @Test
    fun `the caller hangs up during the ring - the note says Caller left and the row is marked missed`() {
        val deps = passingDeps()
        val call = FakeCall(handle = NUMBER)
        val coordinator = ScreeningCoordinator(deps, listener, DirectExecutor())
        coordinator.admit(call)

        coordinator.release(call.key)

        assertEquals(listOf(PassState.CallerLeft), deps.ringEnds)
        assertEquals(listOf(Some(CallOutcome.CallerLeft)), deps.saved.map { it.note.content.map { c -> c.outcome } })
        assertEquals(listOf(CallLogKey(NUMBER, FAKE_CALL_START_MS)), deps.missed)
        assertFalse(coordinator.isScreeningKey(call.key))
        assertEquals(0, deps.timer.pending)
    }

    @Test
    fun `the owner answers - the note says Answered by you and the host shows the call as normal`() {
        val deps = passingDeps()
        val call = FakeCall(handle = NUMBER)
        val coordinator = ScreeningCoordinator(deps, listener, DirectExecutor())
        coordinator.admit(call)

        PassRegistry.dispatch(PassEvent.UserAnswered)
        coordinator.release(call.key)

        assertEquals(listOf(PassState.Answered), deps.ringEnds)
        assertEquals(listOf(Some(CallOutcome.AnsweredByYou)), deps.saved.map { it.note.content.map { c -> c.outcome } })
        assertTrue(deps.missed.isEmpty())
        assertTrue(call.reports.any { (state, _) -> state == ScreeningState.Answered })
        assertEquals(1, deps.controls.single().earpieceCalls)
    }

    @Test
    fun `no answer for the ring time - the note says No answer and the call ends`() {
        val deps = passingDeps()
        val call = FakeCall(handle = NUMBER)
        val coordinator = ScreeningCoordinator(deps, listener, DirectExecutor())
        coordinator.admit(call)

        deps.timer.advance(RING_MS)
        coordinator.release(call.key)

        assertEquals(listOf(PassState.TimedOut), deps.ringEnds)
        assertEquals(listOf(Some(CallOutcome.NoAnswer)), deps.saved.map { it.note.content.map { c -> c.outcome } })
    }
}

/** True while the engine hides the call from the host. */
private fun ScreeningCoordinator.isScreeningKey(key: Any): Boolean = silent.contains(key)

class MissedMarkerTest {
    private class FakeLog(
        private val rows: MutableList<List<LogRow>>,
        private val changed: Int = 1,
    ) : CallLogUpdates {
        val marked = mutableListOf<List<Long>>()
        val asked = mutableListOf<Pair<Long, Long>>()

        override fun rowsBetween(
            fromMs: Long,
            toMs: Long,
        ): List<LogRow> {
            asked.add(fromMs to toMs)
            return if (rows.isEmpty()) emptyList() else rows.removeFirst()
        }

        override fun markMissed(ids: List<Long>): Int {
            marked.add(ids)
            return changed
        }
    }

    private val key = CallLogKey(NUMBER, 100_000L)
    private val sleeps = mutableListOf<Long>()
    private val row = LogRow(7L, NUMBER, 100_500L)

    @Test
    fun `the row of the call is marked missed at the first try`() {
        val log = FakeLog(mutableListOf(listOf(row, LogRow(8L, "+48999000001", 100_000L))))

        assertTrue(MissedMarker(log, sleeps::add).mark(key))

        assertEquals(listOf(listOf(7L)), log.marked)
        assertEquals(listOf(90_000L to 110_000L), log.asked)
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun `Telecom writes the row late - the marker waits and asks again`() {
        val log = FakeLog(mutableListOf(emptyList(), emptyList(), listOf(row)))

        assertTrue(MissedMarker(log, sleeps::add).mark(key))

        assertEquals(listOf(1_000L, 1_000L), sleeps)
        assertEquals(listOf(listOf(7L)), log.marked)
    }

    @Test
    fun `no row after five tries gives false and writes nothing`() {
        val log = FakeLog(mutableListOf())

        assertFalse(MissedMarker(log, sleeps::add).mark(key))

        assertEquals(5, log.asked.size)
        assertTrue(log.marked.isEmpty())
    }

    @Test
    fun `a write that changes no row is tried again`() {
        val log = FakeLog(mutableListOf(listOf(row), listOf(row), listOf(row), listOf(row), listOf(row)), changed = 0)

        assertFalse(MissedMarker(log, sleeps::add).mark(key))

        assertEquals(5, log.marked.size)
    }

    @Test
    fun `only rows with the same number belong to the call`() {
        val rows = listOf(row, LogRow(8L, "+48999000001", 100_000L), LogRow(9L, "48111000004", 100_100L))

        assertEquals(listOf(7L, 9L), rowIdsFor(key, rows))
    }

    @Test
    fun `the rows of a cursor keep the id, the number and the start`() {
        val cursor = cursorOf(listOf(listOf(7L, NUMBER, 100_500L), listOf(8L, "", 5L)))

        assertEquals(listOf(row, LogRow(8L, "", 5L)), logRowsOf(cursor))
        assertEquals(emptyList<LogRow>(), logRowsFrom { null })
        assertEquals(emptyList<LogRow>(), logRowsFrom { error("no permission") })
        assertEquals(listOf(row), logRowsFrom { cursorOf(listOf(listOf(7L, NUMBER, 100_500L))) })
    }

    @Test
    fun `a failed update changes no row`() {
        assertEquals(2, changedRows { 2 })
        assertEquals(0, changedRows { error("no permission") })
    }
}

class RingerTest {
    private class FakeRingDevice(
        private val mode: RingerMode,
        private val dnd: Boolean = false,
    ) : RingDevice {
        val events = mutableListOf<String>()

        override fun ringerMode(): RingerMode = mode

        override fun doNotDisturb(): Boolean = dnd

        override fun playRingtone() {
            events.add("sound")
        }

        override fun vibrate() {
            events.add("vibrate")
        }

        override fun stop() {
            events.add("stop")
        }
    }

    @AfterEach
    fun stopActive() {
        ActiveRinger.stop()
    }

    @Test
    fun `normal mode plays the ringtone and vibrates`() {
        val device = FakeRingDevice(RingerMode.Normal)

        Ringer(device).start()

        assertEquals(listOf("sound", "vibrate"), device.events)
    }

    @Test
    fun `vibrate mode only vibrates`() {
        val device = FakeRingDevice(RingerMode.Vibrate)

        Ringer(device).start()

        assertEquals(listOf("vibrate"), device.events)
    }

    @Test
    fun `silent mode and do not disturb make no sound and no vibration`() {
        val silent = FakeRingDevice(RingerMode.Silent)
        val dnd = FakeRingDevice(RingerMode.Normal, dnd = true)

        Ringer(silent).start()
        Ringer(dnd).start()

        assertEquals(emptyList<String>(), silent.events)
        assertEquals(emptyList<String>(), dnd.events)
    }

    @Test
    fun `stop stops the sound and the vibration`() {
        val device = FakeRingDevice(RingerMode.Normal)

        Ringer(device).stop()

        assertEquals(listOf("stop"), device.events)
    }

    @Test
    fun `a new ring stops the old one and the active ring stops once`() {
        val first = FakeRingDevice(RingerMode.Normal)
        val second = FakeRingDevice(RingerMode.Normal)

        ActiveRinger.start(Ringer(first))
        ActiveRinger.start(Ringer(second))
        ActiveRinger.stop()
        ActiveRinger.stop()

        assertEquals(listOf("sound", "vibrate", "stop"), first.events)
        assertEquals(listOf("sound", "vibrate", "stop"), second.events)
    }
}

class PassActionTest {
    @Test
    fun `the two buttons give the answer and the decline`() {
        assertEquals(Some(PassEvent.UserAnswered), passEventOf(ACTION_PASS_ANSWER))
        assertEquals(Some(PassEvent.UserDeclined), passEventOf(ACTION_PASS_DECLINE))
    }

    @Test
    fun `an unknown or missing action gives no event`() {
        assertEquals(None, passEventOf("android.intent.action.VIEW"))
        assertEquals(None, passEventOf(null))
    }

    @Test
    fun `an action with no call that rings does nothing`() {
        dispatchPassAction(ACTION_PASS_ANSWER)
        dispatchPassAction(null)

        assertEquals(0, PassRegistry.size())
    }

    @Test
    fun `pick runs only the branch that the condition chooses`() {
        val ran = mutableListOf<String>()

        assertEquals("a", pick(true, { ran.add("yes").let { "a" } }, { ran.add("no").let { "b" } }))
        assertEquals("b", pick(false, { ran.add("yes").let { "a" } }, { ran.add("no").let { "b" } }))
        assertEquals(listOf("yes", "no"), ran)
    }
}
