package io.github.tomiwu.callfilter.core

/** Events that advance the call policy orchestrator. */
sealed interface CallPolicyEvent {
    data class Silence(
        val event: PostAnswerTimingEvent,
    ) : CallPolicyEvent

    /** The edge reports that the pre-recorded greeting finished playing. */
    data object GreetingFinished : CallPolicyEvent

    data class Classifier(
        val event: OfflineClassifierEvent,
    ) : CallPolicyEvent
}
