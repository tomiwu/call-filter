package io.github.tomiwu.callfilter.screening

import io.github.tomiwu.callfilter.app.ifPresent
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.PassState
import io.github.tomiwu.callfilter.core.PhoneNumber
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService

/**
 * Edge: the calls that the engine took, from the take to the end of the screening.
 * A call is taken at once (ring delay 0) or after it has rung for the delay (see [RingDelay]).
 * The flow blocks, so it runs on the one thread of the executor.
 */
internal class CallTaker(
    private val deps: ScreeningDeps,
    private val executor: ExecutorService,
    private val notes: PendingNotes,
) {
    private val taken = ConcurrentHashMap<Any, TakenCall>()

    /** The calls that wait for a decision. A call leaves the set when the flow ends or the call leaves. */
    val pending: MutableSet<Any> = ConcurrentHashMap.newKeySet()

    /** The calls that the engine took with no ring. The host shows nothing for them. */
    val silent: MutableSet<Any> = ConcurrentHashMap.newKeySet()

    val ringDelay = RingDelay(deps, executor, ::screenAfterDelay)

    /** True when the engine takes the call with no ring (delay 0). False when the call rings first. */
    fun take(
        call: ScreenedCall,
        admitted: Admitted,
    ): Boolean =
        deps.answerDelayMs().let { delayMs ->
            (delayMs <= 0).also { immediate ->
                if (immediate) startSilent(call, admitted) else ringDelay.start(call, admitted, delayMs)
            }
        }

    private fun startSilent(
        call: ScreenedCall,
        admitted: Admitted,
    ) {
        logStep("ring", "decision Silent")
        silent.add(call.key)
        val entry = takeCall(call, admitted)
        executor.execute { runIfStillTaken(call, admitted.number, entry) }
    }

    private fun takeCall(
        call: ScreenedCall,
        admitted: Admitted,
    ): TakenCall =
        TakenCall(call, deps.newSession(admitted.greeting), deps.newControl(call)).also { entry ->
            taken[call.key] = entry
            pending.add(call.key)
        }

    /** The ring delay has passed and the call still rings: answer and screen it. */
    private fun screenAfterDelay(
        call: ScreenedCall,
        admitted: Admitted,
    ) = runIfStillTaken(call, admitted.number, takeCall(call, admitted))

    private fun runIfStillTaken(
        call: ScreenedCall,
        number: PhoneNumber,
        entry: TakenCall,
    ) {
        if (taken[call.key] === entry) {
            val pass = deps.newPassThrough(call, entry.control) { state -> passEnded(call, state) }
            runScreening(deps, call, number, entry, pass).onSome { note -> notes.keep(call, number, note) }
            pending.remove(call.key)
            clearSilentUnlessRinging(call.key)
            if (taken[call.key] !== entry) notes.save(call.key)
        } else {
            logStep("screening", "skipped: the call left before its turn")
        }
    }

    /** A call that rings for the owner stays silent for the host until the ring ends. */
    private fun clearSilentUnlessRinging(key: Any) {
        if (!PassRegistry.rings(key)) silent.remove(key)
    }

    /** The pass-through of [call] ended: the note gets its outcome, and the host may show the call as normal. */
    private fun passEnded(
        call: ScreenedCall,
        state: PassState,
    ) {
        notes.passEnded(call.key, state)
        silent.remove(call.key)
    }

    /** The call left: stop the reads and put the call audio back. A call that was not taken has no effect. */
    fun leave(key: Any) {
        silent.remove(key)
        PassRegistry.callGone(key)
        ringDelay.forget(key)
        taken.remove(key).ifPresent { entry ->
            entry.session.stopReads()
            entry.control.restore()
            if (pending.remove(key)) entry.call.report(ScreeningState.Ended, "")
        }
    }
}
