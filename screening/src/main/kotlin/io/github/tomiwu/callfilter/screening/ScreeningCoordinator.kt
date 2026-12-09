package io.github.tomiwu.callfilter.screening

import android.content.Context
import android.telecom.Call
import android.telecom.CallAudioState
import io.github.tomiwu.callfilter.app.ifPresent
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.NO_GREETING_NOTE
import io.github.tomiwu.callfilter.core.PhoneNumber
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Edge: the screening engine. A host app (an in-call service) forwards the Telecom events to it.
 * - [onCallAdded] gives true when the engine takes the call: an unknown incoming caller, the filter on,
 *   and a greeting that exists. Then the engine answers, plays the greeting, listens, and decides.
 *   It gives false for a contact, an outgoing call, a call with no valid number, or the filter off.
 *   Then the host handles the call as normal and rings for an incoming call.
 * - [onCallRemoved] stops the screening of a call that left and puts the call audio back.
 *   It also saves the one note of the call for the call list (see [ScreeningNoteStore]).
 * - [onAudioStateChanged] keeps the audio route that the speaker check needs.
 * - [isScreening] is true from the take of a call until its decision.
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
    private val taken = ConcurrentHashMap<Any, TakenCall>()
    private val notes = PendingNotes(deps)

    /** The calls that wait for a decision. A call leaves the set when the flow ends or the call leaves. */
    internal val pending: MutableSet<Any> = ConcurrentHashMap.newKeySet()

    override fun onCallAdded(call: Call): Boolean = admit(TelecomScreenedCall(call, listener))

    override fun onCallRemoved(call: Call) = release(call)

    override fun onAudioStateChanged(state: CallAudioState) = onAudioRoute(state.isMuted, state.route)

    override fun isScreening(call: Call): Boolean = pending.contains(call)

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
                ifRight = { greeting ->
                    start(call, greeting)
                    true
                },
            )

    private fun start(
        call: ScreenedCall,
        admitted: Admitted,
    ) {
        logStep("ring", "decision Silent")
        val entry = TakenCall(call, deps.newSession(admitted.greeting), deps.newControl(call))
        taken[call.key] = entry
        pending.add(call.key)
        executor.execute { runIfStillTaken(call, admitted.number, entry) }
    }

    private fun runIfStillTaken(
        call: ScreenedCall,
        number: PhoneNumber,
        entry: TakenCall,
    ) {
        if (taken[call.key] === entry) {
            runScreening(deps, call, number, entry).onSome { note -> notes.keep(call, number, note) }
            pending.remove(call.key)
            if (taken[call.key] !== entry) notes.save(call.key)
        } else {
            logStep("screening", "skipped: the call left before its turn")
        }
    }

    /**
     * The call left: stop the reads, put the call audio back. It does nothing for a call that was not taken.
     * A call that leaves with no decision reports Ended, so the host can remove its screening notice.
     */
    internal fun release(key: Any) {
        taken.remove(key).ifPresent { entry ->
            entry.session.stopReads()
            entry.control.restore()
            if (pending.remove(key)) entry.call.report(ScreeningState.Ended, "")
        }
        notes.save(key)
    }
}
