package io.github.tomiwu.callfilter.core

import arrow.core.Either

/**
 * Edge port for the window after the app answers an unknown call.
 * It blocks until the next timing event: a chunk of silence, or the first remote speech.
 * It yields timing facts only. It never hands out audio and never stores audio.
 */
fun interface PostAnswerTimingPort {
    fun nextEvent(): Either<CallFilterError, PostAnswerTimingEvent>
}
