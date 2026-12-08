package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.right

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

    /** Blocks until the next text or timeout event. [OfflineClassifierEvent] carries the listened time. */
    fun nextEvent(): Either<CallFilterError, OfflineClassifierEvent>

    /** Releases the microphone and the recognizer. */
    fun stop(): Either<CallFilterError, Unit>
}

/** Builds the classifier event for [text] heard after [listenedMs]. Blank text at the budget end is a timeout. */
fun sttEvent(
    text: String,
    listenedMs: Long,
): OfflineClassifierEvent =
    if (text.isBlank() && listenedMs >= CLASSIFIER_UNCLEAR_TIMEOUT_MS) {
        OfflineClassifierEvent.ListenTimeout(listenedMs)
    } else {
        OfflineClassifierEvent.TranscriptHeard(text, listenedMs)
    }
