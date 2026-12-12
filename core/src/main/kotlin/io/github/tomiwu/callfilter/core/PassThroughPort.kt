package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.Option

/**
 * Edge port for the pass-through (issue #66). The flow calls it once, after a pass decision.
 * The edge plays the `connecting` clip with the uplink live, mutes the uplink, starts the ring for the owner
 * and returns. The ring then runs by itself: the answer, the decline, the end of the ring time and the hang-up
 * of the caller come from the edge as the events of [passStep].
 * A failure ends the call with the mute first ([PassEffect.AbortCall]) and gives the error.
 */
fun interface PassThroughPort {
    /** [note] is the note of the call, for the text of the call notification. It never holds a transcript. */
    fun begin(note: Option<ScreeningNote>): Either<CallFilterError, Unit>
}
