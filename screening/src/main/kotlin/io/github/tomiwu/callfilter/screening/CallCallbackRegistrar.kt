package io.github.tomiwu.callfilter.screening

import android.os.Handler
import android.os.Looper
import android.telecom.Call

/** Registers and unregisters a call callback. It must be safe to call from a thread with no looper. */
interface CallCallbackRegistrar {
    fun register(callback: Call.Callback)

    fun unregister(callback: Call.Callback)
}

/**
 * The registrar for the Telecom call. The callbacks run on the main looper, so the screening thread,
 * which has no looper, can register and unregister the callback without a crash.
 */
fun telecomRegistrar(call: Call): CallCallbackRegistrar =
    object : CallCallbackRegistrar {
        private val main = Handler(Looper.getMainLooper())

        override fun register(callback: Call.Callback) = call.registerCallback(callback, main)

        override fun unregister(callback: Call.Callback) = call.unregisterCallback(callback)
    }

/**
 * Runs [block] (the blocking screening flow) and calls [onEnd] when the call ends while it runs.
 * [onEnd] must stop the waits of the flow (greeting, microphone reads), so the flow ends at once.
 */
fun <A> untilCallEnds(
    registrar: CallCallbackRegistrar,
    onEnd: () -> Unit,
    block: () -> A,
): A = Registration(registrar, CallEndWatcher(onEnd)).use { block() }

/** Registers a callback at once. [close] unregisters it, also when the block that uses it throws. */
private class Registration(
    private val registrar: CallCallbackRegistrar,
    private val callback: Call.Callback,
) : AutoCloseable {
    init {
        registrar.register(callback)
    }

    override fun close() = registrar.unregister(callback)
}

internal class CallEndWatcher(
    private val onEnd: () -> Unit,
) : Call.Callback() {
    override fun onStateChanged(
        call: Call,
        state: Int,
    ) {
        endIfEnded(state, onEnd)
    }
}

/** Runs [onEnd] when [state] is an ended state. */
internal fun endIfEnded(
    state: Int,
    onEnd: () -> Unit,
) {
    if (isEndedCallState(state)) onEnd()
}

/** True when the call is ending or has ended. */
fun isEndedCallState(state: Int): Boolean = state == Call.STATE_DISCONNECTING || state == Call.STATE_DISCONNECTED
