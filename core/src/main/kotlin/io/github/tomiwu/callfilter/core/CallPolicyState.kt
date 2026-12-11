package io.github.tomiwu.callfilter.core

/** Pure state for the call policy orchestrator. */
sealed interface CallPolicyState {
    /** Contact path: ring only, no screening. */
    data object ContactRing : CallPolicyState

    /** Unknown path: collecting post-answer silence before the greeting. */
    data class UnknownSilence(
        val requiredSilenceMs: Long,
        val timingEvents: List<PostAnswerTimingEvent>,
    ) : CallPolicyState

    /** Unknown path: greeting is playing on the edge. */
    data object AwaitingGreetingDone : CallPolicyState

    /** Unknown path: the streaming listen loop of `listenForDecision` runs. It decides, not the policy. */
    data object Listening : CallPolicyState

    /** Terminal: drop, pass, or robocall already emitted. */
    data object Finished : CallPolicyState
}
