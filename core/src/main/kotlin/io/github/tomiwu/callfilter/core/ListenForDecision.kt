package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.flatMap
import arrow.core.right

/**
 * Streams live text from [stt] into the offline classifier until it decides.
 * The listener is always stopped after a successful start. The first error wins.
 * The edge ends the loop: after the listen budget it must send a timeout event, so the classifier decides.
 */
fun listenForDecision(stt: SpeechToTextPort): Either<CallFilterError, CallDecision> =
    stt.start().flatMap {
        val outcome = listenUntilDecided(stt, OfflineClassifierState.Listening)
        val stopped = stt.stop()
        outcome.flatMap { decision -> stopped.map { decision } }
    }

private fun listenUntilDecided(
    stt: SpeechToTextPort,
    state: OfflineClassifierState,
): Either<CallFilterError, CallDecision> =
    state.callDecision().fold(
        { readStep(stt, state).flatMap { next -> listenUntilDecided(stt, next) } },
        { decision -> decision.right() },
    )

private fun readStep(
    stt: SpeechToTextPort,
    state: OfflineClassifierState,
): Either<CallFilterError, OfflineClassifierState> =
    stt.nextEvent().flatMap { event -> offlineClassifierStep(state, event) }
