package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Option

/**
 * The values for the call note. Each one comes from a fixed rule, never from free text (ADR 0008).
 * A value that matches no rule is [None].
 */
data class NoteSlots(
    val name: Option<String>,
    val company: Option<String>,
    val reason: Option<String>,
    val parcel: Option<String>,
    val callbackTime: Option<String>,
    val callbackNumber: Option<String>,
) {
    companion object {
        /** No slot has a value. */
        val EMPTY: NoteSlots = NoteSlots(None, None, None, None, None, None)
    }
}

/**
 * What the classifier says about one text.
 * [confidence] is the highest probability. [margin] is the gap to the second probability.
 */
data class CallerAssessment(
    val category: CallerCategory,
    val confidence: Double,
    val margin: Double,
    val slots: NoteSlots,
)
