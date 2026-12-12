package io.github.tomiwu.callfilter.screening

import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Edge: stops a scheduled task. It can run more than once. */
internal fun interface Cancellation {
    fun cancel()
}

/**
 * Edge: runs a task after a delay. The device one uses a scheduler. A unit test uses a fake with a fake clock,
 * so the ring time of 10 to 40 seconds needs no real wait.
 */
internal fun interface RingTimer {
    fun schedule(
        delayMs: Long,
        task: Runnable,
    ): Cancellation
}

internal class ScheduledRingTimer(
    private val scheduler: ScheduledExecutorService,
) : RingTimer {
    override fun schedule(
        delayMs: Long,
        task: Runnable,
    ): Cancellation =
        scheduler.schedule(task, delayMs, TimeUnit.MILLISECONDS).let { task ->
            Cancellation { task.cancel(false) }
        }
}
