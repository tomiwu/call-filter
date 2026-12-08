package io.github.tomiwu.callfilter.app.dialer

import android.telecom.Call
import io.github.tomiwu.callfilter.core.CallPhase
import io.github.tomiwu.callfilter.core.CallRegistry
import io.github.tomiwu.callfilter.core.TrackedCall
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Edge: the callbacks that run when the registry or the audio state changes. */
class ChangeListeners {
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun subscribe(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun unsubscribe(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun fire() {
        listeners.forEach { listener -> listener() }
    }
}

/**
 * Edge: the one in-memory registry of the current calls, plus the Telecom handle of each call.
 * [CallFilterInCallService] writes to it on each state change. The in-call screen and the notification read it.
 * It holds a phone number and a contact name in memory only. It never logs them.
 */
object InCallHub {
    private val registry = AtomicReference(CallRegistry())
    private val calls = ConcurrentHashMap<Int, Call>()
    private val nextId = AtomicInteger(1)

    /** Runs on each change of the registry or of the audio state. */
    val changes = ChangeListeners()

    fun snapshot(): CallRegistry = registry.get()

    /** The Telecom call for an id, or an empty result. A map lookup can give null, so the type says so. */
    fun callOf(id: Int): Call? = calls[id]

    /** Starts to track [call]. Returns its id. */
    fun add(
        call: Call,
        number: String,
    ): Int =
        nextId.getAndIncrement().also { id ->
            calls[id] = call
            change { current -> current.put(trackedCall(id, call, number)) }
        }

    /** Reads the new state and the connect time from [call]. */
    fun refresh(call: Call) {
        idOf(call)?.let { id ->
            change { current ->
                current.get(id).fold({ current }, { known -> current.put(refreshed(known, call)) })
            }
        }
    }

    fun setName(
        id: Int,
        name: String,
    ) {
        change { current -> current.get(id).fold({ current }, { known -> current.put(known.copy(name = name)) }) }
    }

    fun remove(call: Call) {
        idOf(call)?.let { id ->
            calls.remove(id)
            change { current -> current.remove(id) }
        }
    }

    private fun idOf(call: Call): Int? = calls.entries.firstOrNull { entry -> entry.value === call }?.key

    private fun change(update: (CallRegistry) -> CallRegistry) {
        registry.updateAndGet { current -> update(current) }
        changes.fire()
    }
}

/** A call that rings is Ringing. Every other live state is Ongoing. A call that ends leaves the registry. */
@Suppress("DEPRECATION")
private fun phaseOf(call: Call): CallPhase =
    if (call.state ==
        Call.STATE_RINGING
    ) {
        CallPhase.Ringing
    } else {
        CallPhase.Ongoing
    }

private fun connectTime(call: Call): Long = call.details?.connectTimeMillis ?: 0L

private fun refreshed(
    known: TrackedCall,
    call: Call,
): TrackedCall = known.copy(phase = phaseOf(call), connectedAtMs = connectTime(call))

private fun trackedCall(
    id: Int,
    call: Call,
    number: String,
): TrackedCall = TrackedCall(id, phaseOf(call), name = "", number = number, connectedAtMs = connectTime(call))
