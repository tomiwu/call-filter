package io.github.tomiwu.callfilter.screening

import android.content.Context
import android.telecom.Call
import android.telecom.CallAudioState
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.NO_GREETING_NOTE
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Edge: the screening engine. A host app (an in-call service) forwards the Telecom events to it.
 * - [onCallAdded] gives true when the engine takes the call at once: an unknown incoming caller, the filter on,
 *   a greeting that exists, and a ring delay of 0. Then the engine answers, plays the greeting, listens, and decides.
 *   It gives false for a contact, an outgoing call, a call with no valid number, or the filter off.
 *   Then the host handles the call as normal and rings for an incoming call.
 *   With a ring delay above 0 an unknown caller also gives false: the call rings and the host shows it.
 *   The engine waits for the delay in the background (see `awaitAnswerTime` in `:core`). It then answers and screens
 *   the call, unless the user answered, the user rejected it, or the caller hung up. Then it does nothing:
 *   the call is a normal call, a missed call has no screening note.
 * - [onAnswerRequested] tells the engine that the user tapped Answer, before Telecom shows the new state.
 * - [onCallRemoved] stops the screening of a call that left and puts the call audio back.
 *   It also saves the one note of the call for the call list (see [ScreeningNoteStore]).
 * - [onAudioStateChanged] keeps the audio route that the speaker check needs.
 * - [isScreening] is true from the silent take of a call until its decision. A call that rang first is never
 *   silent, so the host keeps its notification up to date.
 * The engine reports the state of each taken call to the [ScreeningListener].
 * The flow blocks on the microphone and the speaker, so it runs on one background thread.
 * Logs hold state names, counts and class names only: never a number, a transcript, or a token.
 */
class ScreeningCoordinator internal constructor(
    private val deps: ScreeningDeps,
    private val listener: ScreeningListener,
    private val executor: ExecutorService,
) : ScreeningEngine,
    AutoCloseable {
    constructor(
        context: Context,
        config: ScreeningConfig,
        telecom: TelecomActions,
        listener: ScreeningListener,
    ) : this(
        DeviceScreeningDeps(context.applicationContext, config, telecom),
        listener,
        Executors.newSingleThreadExecutor(),
    )

    private val admission = Admission(deps)
    private val notes = PendingNotes(deps)
    private val taker = CallTaker(deps, executor, notes)

    /** The calls that wait for a decision. A call leaves the set when the flow ends or the call leaves. */
    internal val pending: MutableSet<Any> get() = taker.pending

    /** The calls that the engine took with no ring. The host shows nothing for them. */
    internal val silent: MutableSet<Any> get() = taker.silent

    /** Tells the engine that the user answered a call. The key is the one of [ScreenedCall.key]. */
    internal fun answerRequested(key: Any) = taker.ringDelay.requestAnswer(key)

    override fun onCallAdded(call: Call): Boolean = admit(TelecomScreenedCall(call, listener))

    override fun onCallRemoved(call: Call) = release(call)

    override fun onAudioStateChanged(state: CallAudioState) = onAudioRoute(state.isMuted, state.route)

    override fun isScreening(call: Call): Boolean = silent.contains(call)

    override fun onAnswerRequested(call: Call) = answerRequested(call)

    /** Call it when the host service ends. It stops the screening thread. */
    override fun close() = executor.shutdown()

    internal fun onAudioRoute(
        muted: Boolean,
        route: Int,
    ) {
        deps.noteAudioRoute(route)
        logStep("audio", "muted=$muted route=${audioRouteName(route)}")
    }

    internal fun admit(call: ScreenedCall): Boolean =
        isIncomingDirection(call.direction) &&
            admission.eligible(call).fold(
                ifLeft = { refused ->
                    logStep("screening", refused.detail)
                    refused.noGreetingFor.onSome { number -> notes.keep(call, number, NO_GREETING_NOTE) }
                    false
                },
                ifRight = { greeting -> taker.take(call, greeting) },
            )

    /**
     * The call left: stop the reads, put the call audio back. It does nothing for a call that was not taken.
     * A call that leaves with no decision reports Ended, so the host can remove its screening notice.
     */
    internal fun release(key: Any) {
        taker.leave(key)
        notes.save(key)
    }
}
