package io.github.tomiwu.callfilter.core

import arrow.core.Either

/**
 * Edge port for live offline speech-to-text on the microphone.
 * The port yields text events only. It never hands out audio and never stores audio.
 */
interface SpeechToTextPort {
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
    when {
        text.isBlank() && listenedMs >= CLASSIFIER_UNCLEAR_TIMEOUT_MS -> {
            OfflineClassifierEvent.ListenTimeout(listenedMs)
        }

        else -> {
            OfflineClassifierEvent.TranscriptHeard(text, listenedMs)
        }
    }
