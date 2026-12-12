package io.github.tomiwu.callfilter.screening

import arrow.core.Either
import arrow.core.None
import arrow.core.Option
import arrow.core.Some
import arrow.core.flatMap
import arrow.core.getOrElse
import arrow.core.left
import arrow.core.right
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.PassClips
import io.github.tomiwu.callfilter.core.PassEffect
import io.github.tomiwu.callfilter.core.PassEvent
import io.github.tomiwu.callfilter.core.PassState
import io.github.tomiwu.callfilter.core.PassStep
import io.github.tomiwu.callfilter.core.PassThroughPort
import io.github.tomiwu.callfilter.core.ScreeningNote
import io.github.tomiwu.callfilter.core.catching
import io.github.tomiwu.callfilter.core.passStart
import io.github.tomiwu.callfilter.core.passStep
import io.github.tomiwu.callfilter.core.ringDetail
import io.github.tomiwu.callfilter.core.screeningNoteText
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

/**
 * Edge: the pass-through of one passed call (issue #66). The pure machine of `:core` ([passStep]) decides.
 * This class keeps the state, runs the commands of each step ([PassEffects]) and feeds the events:
 * - the `connecting` clip and the first events come from [begin], on the screening thread;
 * - the answer and the decline come from the notification and the ring screen ([PassRegistry]);
 * - the end of the ring time comes from the [RingTimer];
 * - the hang-up of the caller comes from the Telecom call callback.
 * A step is committed under one lock, and its commands run on the one thread of [executor] in commit order.
 * So a late event can never run its commands before the commands of an earlier step.
 * Logs hold the log words of the machine and class names only: never a number or a transcript.
 */
internal class PassThroughRunner(
    private val call: ScreenedCall,
    private val effects: PassEffects,
    private val executor: Executor,
    private val ended: (PassState) -> Unit,
) : PassThroughPort {
    private val lock = Any()
    private val watcher = CallEndWatcher { on(PassEvent.CallerHungUp) }

    private var state: PassState = PassState.Connecting
    private var clips: PassClips = PassClips(connecting = false, cannotTalk = false)

    @Volatile
    private var failure: Option<CallFilterError> = None

    /**
     * Plays `connecting`, mutes the uplink and starts the ring. It returns when the ring runs, or at once when the
     * call has ended. It gives the error when a command failed: the call is then muted and disconnected.
     */
    override fun begin(note: Option<ScreeningNote>): Either<CallFilterError, Unit> =
        CompletableFuture<Unit>().let { done ->
            effects.noteText = note.map(::screeningNoteText).getOrElse { "" }
            effects.detail = note.map(::ringDetail).getOrElse { emptyList() }
            clips = effects.clipsPresent()
            PassRegistry.add(call.key, this)
            call.registrar.register(watcher)
            synchronized(lock) { commit(firstStep()) }.let { first ->
                executor.execute {
                    drive(first)
                    done.complete(Unit)
                }
            }
            catching("pass start") { done.get() }.flatMap { failure.fold({ Unit.right() }, { error -> error.left() }) }
        }

    /** The detail block of the ring screen while the phone rings for the owner, else none. */
    fun ringDetail(): Option<List<String>> =
        synchronized(lock) { if (state == PassState.RingingForUser) Some(effects.detail) else None }

    private fun firstStep(): PassStep =
        if (effects.callLive()) passStart(clips) else passStep(state, PassEvent.CallerHungUp, clips)

    /** One event from outside: the answer, the decline, the end of the ring time or the hang-up of the caller. */
    fun on(event: PassEvent) {
        synchronized(lock) {
            if (event == PassEvent.CallerHungUp) effects.cancelClips()
            commit(passStep(state, event, clips)).let { step -> executor.execute { drive(step) } }
        }
    }

    private fun commit(step: PassStep): PassStep = step.also { applyStep(step) }

    private fun applyStep(step: PassStep) {
        val wasLive = !state.finished
        state = step.state
        logWord(step.log)
        finishWhenEnded(endedNow(wasLive, step.state), step.state)
    }

    private fun finishWhenEnded(
        ended: Boolean,
        last: PassState,
    ) {
        if (ended) finish(last)
    }

    private fun finish(last: PassState) {
        effects.cancelRing()
        call.registrar.unregister(watcher)
        PassRegistry.remove(call.key)
        ended(last)
    }

    /** Runs the commands of [step]. A command that gives an event (the clip ended, a command failed) continues here. */
    private tailrec fun drive(step: PassStep) {
        when (val follow = runEffects(step.effects)) {
            is Some -> drive(synchronized(lock) { commit(passStep(state, follow.value, clips)) })
            None -> Unit
        }
    }

    /**
     * Runs every command, also after a failed one: a decline must hang up even when the clip failed.
     * Gives Failed after a failure, ConnectingDone after the `connecting` clip, or no event.
     */
    private fun runEffects(commands: List<PassEffect>): Option<PassEvent> =
        commands.mapNotNull { effect -> effects.run(effect, ::on).leftOrNull() }.let { errors ->
            when {
                errors.isNotEmpty() -> Some(PassEvent.Failed).also { failure = Some(errors.first()) }
                PassEffect.PlayConnecting in commands -> Some(PassEvent.ConnectingDone)
                else -> None
            }
        }
}

private fun logWord(word: Option<String>) {
    word.onSome { logStep("pass", it) }
}

/** True when a live pass-through reached its end with this step. */
private fun endedNow(
    wasLive: Boolean,
    next: PassState,
): Boolean = wasLive && next.finished
