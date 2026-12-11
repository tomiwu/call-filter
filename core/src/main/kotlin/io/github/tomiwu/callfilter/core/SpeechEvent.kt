package io.github.tomiwu.callfilter.core

/** Text events of the live speech-to-text. Text only; no audio. */
sealed interface SpeechEvent {
    /** The text of the answer so far: the ended utterances and the running one. Vosk partial result. */
    data class Partial(
        val text: String,
    ) : SpeechEvent

    /** An utterance ended. [text] is the text of the whole answer so far. Vosk final result. */
    data class Final(
        val text: String,
    ) : SpeechEvent
}
