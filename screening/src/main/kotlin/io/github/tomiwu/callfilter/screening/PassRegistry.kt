package io.github.tomiwu.callfilter.screening

import arrow.core.Option
import arrow.core.firstOrNone
import arrow.core.flatMap
import io.github.tomiwu.callfilter.core.PassEvent
import java.util.concurrent.ConcurrentHashMap

/**
 * Edge: the passed calls that ring for the owner now. The notification buttons and the ring screen are static
 * entry points, so they find the call here. A call leaves the registry when its pass-through ends.
 */
internal object PassRegistry {
    private val runners = ConcurrentHashMap<Any, PassThroughRunner>()

    fun add(
        key: Any,
        runner: PassThroughRunner,
    ) {
        runners[key] = runner
    }

    fun remove(key: Any) {
        runners.remove(key)
    }

    /** The event goes to every call that rings. There is one call at a time on the phone of the owner. */
    fun dispatch(event: PassEvent) = runners.values.forEach { runner -> runner.on(event) }

    /** The detail block of the call that rings for the owner now, or none when no call rings. */
    fun ringDetail(): Option<List<String>> =
        runners.values
            .map(PassThroughRunner::ringDetail)
            .firstOrNone { it.isSome() }
            .flatMap { it }

    /** The Answer button of the in-call screen. True when a call rings and the state machine took the event. */
    fun answerRinging(): Boolean = respond(PassEvent.UserAnswered)

    /** The Decline button of the in-call screen. True when a call rings and the state machine took the event. */
    fun declineRinging(): Boolean = respond(PassEvent.UserDeclined)

    private fun respond(event: PassEvent): Boolean = ringDetail().isSome().also { rings -> if (rings) dispatch(event) }

    /** The call [key] left. It does nothing for a call that does not ring. */
    fun callGone(key: Any) = runners[key]?.on(PassEvent.CallerHungUp)

    /** True while the call [key] rings for the owner. */
    fun rings(key: Any): Boolean = runners.containsKey(key)

    fun size(): Int = runners.size
}
