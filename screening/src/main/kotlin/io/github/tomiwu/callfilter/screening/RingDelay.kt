package io.github.tomiwu.callfilter.screening

import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.app.logWarn
import io.github.tomiwu.callfilter.core.AnswerDelayVerdict
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService

/**
 * Edge: the ring delay of an unknown call. The call rings and the host shows it. In the background this class
 * waits for the delay (the pure rule is in `:core`, see `awaitAnswerTime`). It calls [onElapsed] only when the call
 * still rings at the end: the user did not answer, the user did not reject it, and the caller did not hang up.
 * The log lines hold the delay and a reason, never a number.
 */
internal class RingDelay(
    private val deps: ScreeningDeps,
    private val executor: ExecutorService,
    private val onElapsed: (ScreenedCall, Admitted) -> Unit,
) {
    private val answerRequests: MutableSet<Any> = ConcurrentHashMap.newKeySet()

    /** The user tapped Answer on the call [key]. Telecom can still show RINGING for a moment, so keep the fact. */
    fun requestAnswer(key: Any) {
        answerRequests.add(key)
    }

    fun forget(key: Any) {
        answerRequests.remove(key)
    }

    fun start(
        call: ScreenedCall,
        admitted: Admitted,
        delayMs: Long,
    ) {
        logStep("ring", "decision Ring, answer after $delayMs ms")
        val startMs = deps.clock.nowMs()
        executor.execute { wait(call, admitted, delayMs, startMs) }
    }

    private fun wait(
        call: ScreenedCall,
        admitted: Admitted,
        delayMs: Long,
        startMs: Long,
    ) {
        awaitRingDelay(deps, call, delayMs, startMs) { answerRequests.contains(call.key) }.fold(
            ifLeft = { error ->
                logWarn("delay", "wait failed: ${error.javaClass.simpleName}, the call keeps ringing")
            },
            ifRight = { verdict ->
                logStep("delay", delayEndLine(verdict))
                if (verdict == AnswerDelayVerdict.AnswerNow) onElapsed(call, admitted)
            },
        )
        forget(call.key)
    }
}
