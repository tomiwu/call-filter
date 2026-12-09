package io.github.tomiwu.callfilter.screening

import android.content.Context
import android.telecom.Call
import android.telecom.CallAudioState
import io.github.tomiwu.callfilter.app.ifPresent
import io.github.tomiwu.callfilter.app.logStep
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
 * - [onAudioStateChanged] keeps the audio route that the speaker check needs.
 * The engine reports the state of each taken call to the [ScreeningListener].
 * The flow blocks on the microphone and the speaker, so it runs on one background thread.
 * Logs hold state names, counts and class names only: never a number, a transcript, or a token.
 */
class ScreeningCoordinator internal constructor(
    private val deps: ScreeningDeps,
    private val listener: ScreeningListener,
    private val executor: ExecutorService,
) : AutoCloseable {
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

    fun onCallAdded(call: Call): Boolean = admit(TelecomScreenedCall(call, listener))

    fun onCallRemoved(call: Call) = release(call)

    fun onAudioStateChanged(state: CallAudioState) = onAudioRoute(state.isMuted, state.route)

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
        if (isIncomingDirection(call.direction)) admitIncoming(call) else false

    private fun admitIncoming(call: ScreenedCall): Boolean =
        admission.eligible(call).fold(
            ifLeft = { detail ->
                logStep("screening", detail)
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
        val entry = TakenCall(deps.newSession(admitted.greeting), deps.newControl(call))
        taken[call.key] = entry
        executor.execute { runIfStillTaken(call, admitted.number, entry) }
    }

    private fun runIfStillTaken(
        call: ScreenedCall,
        number: PhoneNumber,
        entry: TakenCall,
    ) {
        if (taken[call.key] === entry) {
            runScreening(deps, call, number, entry)
        } else {
            logStep("screening", "skipped: the call left before its turn")
        }
    }

    /** The call left: stop the reads, put the call audio back. It does nothing for a call that was not taken. */
    internal fun release(key: Any) {
        taken.remove(key).ifPresent { entry ->
            entry.session.stopReads()
            entry.control.restore()
        }
    }
}
