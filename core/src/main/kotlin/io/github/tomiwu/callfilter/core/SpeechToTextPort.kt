package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.right

/** The Vosk endpointer delays in seconds: start of speech (max wait), end of speech, and the longest utterance. */
object EndpointerDelays {
    const val START_MAX_S: Float = 5.0f
    const val END_S: Float = 0.4f
    const val UTTERANCE_MAX_S: Float = 12.0f
}

/** The edge reads one partial result for each chunk of this many milliseconds of audio. */
const val PARTIAL_INTERVAL_MS: Int = 200

/**
 * Edge port for live offline speech-to-text on the microphone.
 * The port yields text events only. It never hands out audio and never stores audio.
 */
interface SpeechToTextPort {
    /**
     * Starts loading the offline model when the call is answered, in parallel with the greeting.
     * A no-op default is fine for tests. The real edge loads Vosk here and opens the mic in [start].
     */
    fun preloadModel(): Either<CallFilterError, Unit> = Unit.right()

    /** Opens the microphone and the recognizer. */
    fun start(): Either<CallFilterError, Unit>

    /**
     * Blocks until the next result: one [SpeechEvent.Partial] for each [PARTIAL_INTERVAL_MS] of audio, or a
     * [SpeechEvent.Final] when the endpointer ends an utterance.
     */
    fun nextEvent(): Either<CallFilterError, SpeechEvent>

    /**
     * Drops the audio and the text heard so far and starts a new answer. The flow calls it after the
     * "ask again" clip, so the clip is not heard as the answer of the caller.
     */
    fun discardHeard(): Either<CallFilterError, Unit>

    /** Releases the microphone and the recognizer. */
    fun stop(): Either<CallFilterError, Unit>
}
