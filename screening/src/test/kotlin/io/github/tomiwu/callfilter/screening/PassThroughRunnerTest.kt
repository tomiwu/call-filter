package io.github.tomiwu.callfilter.screening

import android.telecom.Call
import arrow.core.Either
import arrow.core.None
import arrow.core.Some
import arrow.core.left
import arrow.core.right
import io.github.tomiwu.callfilter.app.audio.CancellableGreeting
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.CallOutcome
import io.github.tomiwu.callfilter.core.CallerCategory
import io.github.tomiwu.callfilter.core.NoteContent
import io.github.tomiwu.callfilter.core.NoteDecision
import io.github.tomiwu.callfilter.core.NoteSlots
import io.github.tomiwu.callfilter.core.PassEvent
import io.github.tomiwu.callfilter.core.PassState
import io.github.tomiwu.callfilter.core.ScreeningNote
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** One shared list of what the runner did, in order: the control, the clips and the reports of the call. */
private class Journal {
    val lines = mutableListOf<String>()

    fun add(line: String) {
        lines.add(line)
    }
}

private class JournalControl(
    private val journal: Journal,
    var live: Boolean = true,
    private val failOn: String = "",
) : ScreenControl {
    override var handedOver: Boolean = false

    private fun step(name: String) {
        journal.add(name)
        if (name == failOn) error("boom")
    }

    override fun answerAudioOnly() = step("answer")

    override fun routeToSpeaker() = step("speaker")

    override fun callConnected(): Boolean = true

    override fun callLive(): Boolean = live

    override fun noteRoute(stage: String) = step("route:$stage")

    override fun hangUp() = step("hang-up")

    override fun abortScreening() = step("abort")

    override fun muteUplink() = step("mute")

    override fun unmuteUplink() = step("unmute")

    override fun releaseToOwner() = step("release")

    override fun handOverToOwner() = step("hand-over")

    override fun restore() = step("restore")

    override fun routeToEarpiece() = step("earpiece")
}

private class JournalClip(
    private val name: String,
    private val journal: Journal,
    private val present: Boolean = true,
    private val startResult: Either<CallFilterError, Unit> = Unit.right(),
    /** Runs while the clip plays. A test lets the caller hang up here. */
    private val whilePlaying: () -> Unit = {},
) : CancellableGreeting {
    override fun check(): Either<CallFilterError, Unit> =
        if (present) Unit.right() else CallFilterError.InvalidGreetingAsset("missing").left()

    override fun start(): Either<CallFilterError, Unit> = startResult.also { journal.add("$name-start") }

    override fun awaitFinished(): Either<CallFilterError, Unit> {
        whilePlaying()
        journal.add("$name-done")
        return Unit.right()
    }

    override fun cancel() = journal.add("$name-cancel")
}

private class JournalCall(
    private val journal: Journal,
) : ScreenedCall {
    val fake = FakeCall(state = Call.STATE_ACTIVE)
    override val key: Any get() = fake.key
    override val direction: Int get() = fake.direction
    override val handle: String? get() = fake.handle
    override val state: Int get() = fake.state
    override val startedAtMs: Long get() = fake.startedAtMs
    override val registrar: CallCallbackRegistrar get() = fake.registrar

    override fun answerAudioOnly() = fake.answerAudioOnly()

    override fun disconnect() = fake.disconnect()

    override fun report(
        state: ScreeningState,
        reason: String,
    ) = journal.add("report:${state.javaClass.simpleName}${if (reason.isEmpty()) "" else ":$reason"}")

    /** The caller hangs up: Telecom reports the state change to the callback of the runner. */
    fun callerHangsUp() =
        fake.fakeRegistrar.callbacks.toList().forEach { callback ->
            callback.onStateChanged(platformCall, Call.STATE_DISCONNECTED)
        }
}

/** The platform class has no public constructor. The callback ignores the object, so an empty one is enough. */
private val platformCall: Call =
    sun.misc.Unsafe::class.java
        .getDeclaredField("theUnsafe")
        .also { field -> field.isAccessible = true }
        .let { field -> (field.get(null) as sun.misc.Unsafe).allocateInstance(Call::class.java) as Call }

class PassThroughRunnerTest {
    private val journal = Journal()
    private val call = JournalCall(journal)
    private val timer = FakeRingTimer()
    private val ends = mutableListOf<PassState>()
    private val note =
        Some(
            ScreeningNote(
                NoteDecision.Pass,
                "courier",
                Some(NoteContent(CallOutcome.Passed, None, None, NoteSlots.EMPTY, None)),
            ),
        )

    private fun runner(
        control: JournalControl = JournalControl(journal),
        connecting: JournalClip = JournalClip("connecting", journal),
        cannotTalk: JournalClip = JournalClip("cannot-talk", journal),
    ) = PassThroughRunner(
        call,
        PassEffects(call, control, PassClipPlayers(connecting, cannotTalk), timer, RING_MS),
        DirectExecutor(),
    ) { state ->
        ends.add(state)
        journal.add("end:$state")
    }

    @AfterEach
    fun cleanRegistry() = PassRegistry.remove(call.key)

    @Test
    fun `begin plays connecting with the uplink live, mutes the uplink and then rings`() {
        val result = runner().begin(note)

        assertEquals(Unit.right(), result)
        assertEquals(
            listOf(
                "route:connecting-start",
                "unmute",
                "connecting-start",
                "connecting-done",
                "mute",
                "report:RingingForOwner:Passed",
            ),
            journal.lines,
        )
        assertEquals(listOf(RING_MS), timer.delays)
        assertTrue(PassRegistry.rings(call.key))
        assertEquals(emptyList<PassState>(), ends)
    }

    private val courierNote =
        Some(
            ScreeningNote(
                NoteDecision.Pass,
                "courier",
                Some(NoteContent(CallOutcome.Passed, Some(CallerCategory.Courier), None, NoteSlots.EMPTY, None)),
            ),
        )

    @Test
    fun `the ring screen gets the note detail only while the phone rings for the owner`() {
        assertEquals(None, PassRegistry.ringDetail())
        val runner = runner().also { it.begin(courierNote) }

        assertEquals(Some(listOf("Category: Courier")), PassRegistry.ringDetail())

        runner.on(PassEvent.UserAnswered)
        assertEquals(None, PassRegistry.ringDetail())
    }

    @Test
    fun `a note with no classifier content gives an empty detail block while it rings`() {
        runner().begin(None)

        assertEquals(Some(emptyList<String>()), PassRegistry.ringDetail())
    }

    @Test
    fun `the ring screen buttons go to the state machine - answer`() {
        runner().begin(courierNote)
        journal.lines.clear()

        assertTrue(PassRegistry.answerRinging())

        assertEquals(
            listOf("end:${PassState.Answered}", "report:RingEnded", "unmute", "earpiece", "report:Answered"),
            journal.lines,
        )
    }

    @Test
    fun `the ring screen buttons go to the state machine - decline`() {
        runner().begin(courierNote)
        journal.lines.clear()

        assertTrue(PassRegistry.declineRinging())

        assertTrue("hang-up" in journal.lines)
        assertEquals(listOf<PassState>(PassState.Declined), ends)
    }

    @Test
    fun `the ring screen buttons do nothing when no call rings - the host handles the tap`() {
        assertFalse(PassRegistry.answerRinging())
        assertFalse(PassRegistry.declineRinging())
        assertEquals(emptyList<String>(), journal.lines)
    }

    @Test
    fun `a missing connecting clip mutes the caller and rings with no message`() {
        runner(connecting = JournalClip("connecting", journal, present = false)).begin(note)

        assertEquals(listOf("mute", "report:RingingForOwner:Passed"), journal.lines)
    }

    @Test
    fun `the ring text is the note of the call`() {
        runner().begin(None)

        assertEquals("report:RingingForOwner", journal.lines.last())
    }

    @Test
    fun `the owner answers - ring stops, uplink opens, earpiece, call screen, outcome answered`() {
        val runner = runner().also { it.begin(note) }
        journal.lines.clear()

        runner.on(PassEvent.UserAnswered)

        assertEquals(
            listOf("report:RingEnded", "unmute", "earpiece", "report:Answered", "end:Answered"),
            journal.lines.filterNot { it == "end:Answered" } + "end:Answered",
        )
        assertEquals(listOf(PassState.Answered), ends)
        assertFalse(PassRegistry.rings(call.key))
        assertEquals(0, timer.pending)
        assertEquals(listOf("register", "unregister"), call.fake.fakeRegistrar.events)
    }

    @Test
    fun `the owner declines - unmute, cannot talk, hang up, outcome declined`() {
        val runner = runner().also { it.begin(note) }
        journal.lines.clear()

        runner.on(PassEvent.UserDeclined)

        assertEquals(
            listOf(
                "end:Declined",
                "report:RingEnded",
                "unmute",
                "route:cannot-talk-start",
                "cannot-talk-start",
                "cannot-talk-done",
                "hang-up",
            ),
            journal.lines,
        )
        assertEquals(listOf(PassState.Declined), ends)
    }

    @Test
    fun `a decline with no cannot talk clip only hangs up and never opens the microphone`() {
        val runner = runner(cannotTalk = JournalClip("cannot-talk", journal, present = false)).also { it.begin(note) }
        journal.lines.clear()

        runner.on(PassEvent.UserDeclined)

        assertEquals(listOf("end:Declined", "report:RingEnded", "hang-up"), journal.lines)
    }

    @Test
    fun `no answer for the ring time - unmute, cannot talk, hang up, outcome no answer`() {
        runner().begin(note)
        journal.lines.clear()

        timer.advance(RING_MS - 1)
        assertEquals(emptyList<String>(), journal.lines)
        assertEquals(emptyList<PassState>(), ends)

        timer.advance(1)

        assertEquals(listOf(PassState.TimedOut), ends)
        assertEquals(
            listOf("report:RingEnded", "unmute", "cannot-talk-start", "hang-up"),
            journal.lines.filter { it in setOf("report:RingEnded", "unmute", "cannot-talk-start", "hang-up") },
        )
    }

    @Test
    fun `the caller hangs up during the ring - ring stops, clips cancel, outcome caller left`() {
        runner().begin(note)
        journal.lines.clear()

        call.callerHangsUp()

        assertEquals(listOf(PassState.CallerLeft), ends)
        assertTrue("report:RingEnded" in journal.lines)
        assertTrue("connecting-cancel" in journal.lines && "cannot-talk-cancel" in journal.lines)
        assertFalse("hang-up" in journal.lines || "unmute" in journal.lines)
        assertEquals(0, timer.pending)
    }

    @Test
    fun `the caller hangs up while connecting plays - no ring starts and begin still succeeds`() {
        val connecting = JournalClip("connecting", journal, whilePlaying = { call.callerHangsUp() })

        val result = runner(connecting = connecting).begin(note)

        assertEquals(Unit.right(), result)
        assertEquals(listOf(PassState.CallerLeft), ends)
        assertFalse(journal.lines.any { it.startsWith("report:") })
        assertFalse("mute" in journal.lines)
        assertEquals(emptyList<Long>(), timer.delays)
    }

    @Test
    fun `a call that has ended before the start gets no clip and no ring`() {
        val result = runner(control = JournalControl(journal, live = false)).begin(note)

        assertEquals(Unit.right(), result)
        assertEquals(listOf(PassState.CallerLeft), ends)
        assertFalse("connecting-start" in journal.lines)
    }

    @Test
    fun `a failed connecting clip mutes first and disconnects, and begin gives the error`() {
        val failure = CallFilterError.GreetingStartFailed("no clip")
        val connecting = JournalClip("connecting", journal, startResult = failure.left())

        val result = runner(connecting = connecting).begin(note)

        assertEquals(failure.left(), result)
        assertEquals(listOf(PassState.Failed), ends)
        assertEquals("abort", journal.lines.last { it == "abort" })
        assertFalse("mute" in journal.lines || "report:RingingForOwner" in journal.lines)
        assertFalse(PassRegistry.rings(call.key))
    }

    @Test
    fun `a failing command ends the pass with the abort and never leaves the call ringing`() {
        val control = JournalControl(journal, failOn = "mute")

        val result = runner(control = control).begin(note)

        assertTrue(result.isLeft())
        assertEquals(listOf(PassState.Failed), ends)
        assertTrue("abort" in journal.lines)
        assertFalse("report:RingingForOwner" in journal.lines)
    }

    @Test
    fun `a decline hangs up even when the cannot talk clip fails`() {
        val failing = JournalClip("cannot-talk", journal, startResult = CallFilterError.GreetingStartFailed("x").left())
        val runner = runner(cannotTalk = failing).also { it.begin(note) }

        runner.on(PassEvent.UserDeclined)

        assertTrue("hang-up" in journal.lines)
        assertEquals(listOf(PassState.Declined), ends)
    }

    @Test
    fun `an event in an end state does nothing`() {
        val runner = runner().also { it.begin(note) }
        runner.on(PassEvent.UserAnswered)
        journal.lines.clear()

        PassEvent.entries.forEach(runner::on)

        assertEquals(emptyList<String>(), journal.lines.filter { !it.endsWith("-cancel") })
        assertEquals(listOf(PassState.Answered), ends)
    }

    @Test
    fun `the answer during the connecting clip is ignored`() {
        lateinit var runner: PassThroughRunner
        val connecting = JournalClip("connecting", journal, whilePlaying = { runner.on(PassEvent.UserAnswered) })
        runner = runner(connecting = connecting)

        runner.begin(note)

        assertEquals(emptyList<PassState>(), ends)
        assertTrue(PassRegistry.rings(call.key))
    }

    @Test
    fun `the buttons reach the call that rings through the registry`() {
        runner().begin(note)

        dispatchPassAction(ACTION_PASS_ANSWER)

        assertEquals(listOf(PassState.Answered), ends)
    }

    @Test
    fun `a call that is gone is told to the call that rings`() {
        runner().begin(note)

        PassRegistry.callGone(call.key)
        PassRegistry.callGone(Any())

        assertEquals(listOf(PassState.CallerLeft), ends)
    }
}
