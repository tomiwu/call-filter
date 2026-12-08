package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.flatMap
import arrow.core.right

/**
 * Streams live text from [stt] into the offline classifier until it decides.
 * When [releaseAfter] is true, the listener stops after a successful start.
 * When [releaseAfter] is false, the caller must call [SpeechToTextPort.stop].
 * The first error wins. The edge ends the loop with a timeout event when the listen budget ends.
 */
fun listenForDecision(
    stt: SpeechToTextPort,
    releaseAfter: Boolean = true,
): Either<CallFilterError, CallDecision> =
    stt.start().flatMap {
        val outcome = listenUntilDecided(stt, OfflineClassifierState.Listening)
        when {
            releaseAfter -> {
                val stopped = stt.stop()
                outcome.flatMap { decision -> stopped.map { decision } }
            }

            else -> {
                outcome
            }
        }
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
