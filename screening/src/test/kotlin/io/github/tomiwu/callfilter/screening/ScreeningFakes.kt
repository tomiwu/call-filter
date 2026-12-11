package io.github.tomiwu.callfilter.screening

import android.telecom.Call
import arrow.core.Either
import arrow.core.Option
import arrow.core.left
import arrow.core.right
import io.github.tomiwu.callfilter.app.audio.CancellableGreeting
import io.github.tomiwu.callfilter.core.CallControlPort
import io.github.tomiwu.callfilter.core.CallDecision
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.ContactsPort
import io.github.tomiwu.callfilter.core.ElapsedClockPort
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.ScreeningNote
import io.github.tomiwu.callfilter.core.ScreeningResult
import io.github.tomiwu.callfilter.core.StoredNote
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

/** Runs each task at once on the calling thread, so a test sees the whole flow. */
internal class DirectExecutor : AbstractExecutorService() {
    private var down = false

    override fun execute(command: Runnable) = command.run()

    override fun shutdown() {
        down = true
    }

    override fun shutdownNow(): MutableList<Runnable> = mutableListOf<Runnable>().also { down = true }

    override fun isShutdown(): Boolean = down

    override fun isTerminated(): Boolean = down

    override fun awaitTermination(
        timeout: Long,
        unit: TimeUnit,
    ): Boolean = down
}

internal class FakeRegistrar : CallCallbackRegistrar {
    val events = mutableListOf<String>()

    override fun register(callback: Call.Callback) {
        events.add("register")
    }

    override fun unregister(callback: Call.Callback) {
        events.add("unregister")
    }
}

internal const val FAKE_CALL_START_MS = 1_700_000_000_000L

internal class FakeCall(
    override val direction: Int = Call.Details.DIRECTION_INCOMING,
    override val handle: String? = "+48111000001",
    override var state: Int = Call.STATE_RINGING,
    override val startedAtMs: Long = FAKE_CALL_START_MS,
) : ScreenedCall {
    val reports = mutableListOf<Pair<ScreeningState, String>>()
    val fakeRegistrar = FakeRegistrar()
    var answered = 0
    var disconnected = 0

    override val key: Any = Any()
    override val registrar: CallCallbackRegistrar get() = fakeRegistrar

    override fun answerAudioOnly() {
        answered++
    }

    override fun disconnect() {
        disconnected++
    }

    override fun report(
        state: ScreeningState,
        reason: String,
    ) {
        reports.add(state to reason)
    }
}

internal class FakeGreeting(
    private val check: Either<CallFilterError, Unit> = Unit.right(),
) : CancellableGreeting {
    var cancelled = 0

    override fun check(): Either<CallFilterError, Unit> = check

    override fun start(): Either<CallFilterError, Unit> = Unit.right()

    override fun awaitFinished(): Either<CallFilterError, Unit> = Unit.right()

    override fun cancel() {
        cancelled++
    }
}

internal class FakeControl : ScreenControl {
    var restored = 0
    override var handedOver = false

    override fun answerAudioOnly() = Unit

    override fun routeToSpeaker() = Unit

    override fun callConnected(): Boolean = true

    override fun callLive(): Boolean = true

    override fun noteRoute(stage: String) = Unit

    override fun hangUp() = Unit

    override fun abortScreening() = Unit

    var muteCalls = 0
    var releaseCalls = 0

    override fun muteUplink() {
        muteCalls++
    }

    var unmuteCalls = 0

    override fun unmuteUplink() {
        unmuteCalls++
    }

    override fun releaseToOwner() {
        releaseCalls++
    }

    override fun handOverToOwner() {
        handedOver = true
    }

    override fun restore() {
        restored++
    }
}

internal class FakeSession(
    private val result: () -> Either<CallFilterError, ScreeningResult>,
    val greeting: FakeGreeting,
) : ScreeningSession {
    var stopped = 0
    var closed = 0
    var screened = 0

    override fun screen(
        number: PhoneNumber,
        contacts: ContactsPort,
        control: CallControlPort,
    ): Either<CallFilterError, ScreeningResult> {
        screened++
        return result()
    }

    override fun stopReads() {
        stopped++
    }

    override fun close() {
        closed++
    }
}

internal class FakeDeps(
    contactNumbers: Set<String> = emptySet(),
    private val filterOn: Boolean = true,
    private val greetingCheck: Either<CallFilterError, Unit> = Unit.right(),
    var result: () -> Either<CallFilterError, CallDecision> = { CallDecision.Ring.right() },
    private val saveFails: Boolean = false,
    private val delayMs: Long = 0,
    /** The note of a decision. A test sets a note with the category and the slots. */
    var noteFor: (CallDecision) -> Option<ScreeningNote> = { decision -> decision.note },
) : ScreeningDeps {
    private val numbers = contactNumbers.map { PhoneNumber(it) }.toSet()
    val sessions = mutableListOf<FakeSession>()
    val controls = mutableListOf<FakeControl>()
    val routes = mutableListOf<Int>()
    val saved = mutableListOf<StoredNote>()

    /** The fake time: it moves only when the engine sleeps. [onSleep] runs after each sleep with the new time. */
    var nowMs = 0L
    var onSleep: (Long) -> Unit = {}
    val sleeps = mutableListOf<Long>()

    override val clock: ElapsedClockPort = ElapsedClockPort { nowMs }

    override fun answerDelayMs(): Long = delayMs

    override fun sleep(ms: Long) {
        sleeps.add(ms)
        nowMs += ms
        onSleep(nowMs)
    }

    override val notes: NoteSaver =
        NoteSaver { stored ->
            if (saveFails) {
                CallFilterError.Unexpected("note save", "disk full").left()
            } else {
                saved.add(stored)
                Unit.right()
            }
        }

    override val contacts: ContactsPort = ContactsPort { number -> number in numbers }

    override fun filterEnabled(): Boolean = filterOn

    override fun newGreeting(): CancellableGreeting = FakeGreeting(greetingCheck)

    override fun newSession(greeting: CancellableGreeting): ScreeningSession =
        FakeSession({
            result().map { decision ->
                ScreeningResult(decision, noteFor(decision))
            }
        }, greeting as FakeGreeting).also { sessions.add(it) }

    override fun newControl(call: ScreenedCall): ScreenControl = FakeControl().also { controls.add(it) }

    override fun noteAudioRoute(route: Int) {
        routes.add(route)
    }
}

internal val NO_GREETING: Either<CallFilterError, Unit> = CallFilterError.InvalidGreetingAsset("missing").left()
