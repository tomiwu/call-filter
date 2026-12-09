package io.github.tomiwu.callfilter.app.dialer

import android.telecom.Call

/**
 * Runs [block] (the blocking screening flow) and calls [onEnd] when the call ends while it runs.
 * [onEnd] must stop the waits of the flow (greeting, microphone reads), so the flow ends at once.
 */
fun <A> untilCallEnds(
    call: Call,
    onEnd: () -> Unit,
    block: () -> A,
): A =
    CallEndWatcher(onEnd).let { watcher ->
        call.registerCallback(watcher)
        try {
            block()
        } finally {
            call.unregisterCallback(watcher)
        }
    }

private class CallEndWatcher(
    private val onEnd: () -> Unit,
) : Call.Callback() {
    override fun onStateChanged(
        call: Call,
        state: Int,
    ) {
        if (state == Call.STATE_DISCONNECTING || state == Call.STATE_DISCONNECTED) onEnd()
    }
}
