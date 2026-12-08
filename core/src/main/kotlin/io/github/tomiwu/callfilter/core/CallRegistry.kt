package io.github.tomiwu.callfilter.core

import arrow.core.Option

/**
 * The current calls, oldest first. The value is immutable: each change returns a new registry.
 * The edge holds the one registry of the process.
 */
data class CallRegistry(
    val calls: List<TrackedCall> = emptyList(),
) {
    /** Adds [call], or replaces the call with the same id in place. */
    fun put(call: TrackedCall): CallRegistry =
        CallRegistry(
            get(call.id).fold(
                { calls + call },
                { calls.map { known -> if (known.id == call.id) call else known } },
            ),
        )

    fun remove(id: Int): CallRegistry = CallRegistry(calls.filterNot { known -> known.id == id })

    fun get(id: Int): Option<TrackedCall> = Option.fromNullable(calls.firstOrNull { known -> known.id == id })

    /** The call the user must see: a ringing call first, else the oldest ongoing call. */
    fun current(): Option<TrackedCall> =
        Option.fromNullable(
            calls.firstOrNull { known -> known.phase == CallPhase.Ringing } ?: calls.firstOrNull(),
        )
}
