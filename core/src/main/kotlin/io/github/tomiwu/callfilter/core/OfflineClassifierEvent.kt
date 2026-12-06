package io.github.tomiwu.callfilter.core

/** Inputs for the offline classifier state machine. Text only; no audio. */
sealed interface OfflineClassifierEvent {
    data class TranscriptHeard(
        val rawText: String,
        val listenedMs: Long,
    ) : OfflineClassifierEvent

    data class ListenTimeout(
        val listenedMs: Long,
    ) : OfflineClassifierEvent
}
