package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Option
import arrow.core.Some

/**
 * One call as the user interface sees it.
 * [name] is the contact name, or blank. [number] is the dial string, or blank.
 * [connectedAtMs] is the wall-clock time when the call became active, or 0 before that.
 * Never write [name] or [number] to a log.
 */
data class TrackedCall(
    val id: Int,
    val phase: CallPhase,
    val name: String,
    val number: String,
    val connectedAtMs: Long,
)

/** The contact name, else the number. None when both are blank: the edge shows a text for an unknown caller. */
fun TrackedCall.title(): Option<String> =
    listOf(name, number)
        .firstOrNull { text -> text.isNotBlank() }
        ?.let { text -> Some(text) }
        ?: None
