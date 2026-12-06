package io.github.tomiwu.callfilter.core

/** Invented timing events after the app answers an unknown call. No audio bytes. */
sealed interface PostAnswerTimingEvent {
    data class Silence(
        val durationMs: Long,
    ) : PostAnswerTimingEvent

    data class RemoteSpeech(
        val pattern: RemoteSpeechPattern,
    ) : PostAnswerTimingEvent
}

enum class RemoteSpeechPattern {
    ObviousAutoDialer,
    Other,
}
