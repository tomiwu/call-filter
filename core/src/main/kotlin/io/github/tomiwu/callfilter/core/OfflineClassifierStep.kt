package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right

/** Default when the caller never matches a pass or drop cue before the listen budget ends. */
val CLASSIFIER_UNCLEAR_DEFAULT: CallDecision = CallDecision.Drop(SalesCategory.Sales)

fun offlineClassifierStep(
    state: OfflineClassifierState,
    event: OfflineClassifierEvent,
): Either<CallFilterError, OfflineClassifierState> =
    when (state) {
        is OfflineClassifierState.Decided -> state.right()
        OfflineClassifierState.Listening -> listeningClassifierStep(event)
    }

private fun listeningClassifierStep(event: OfflineClassifierEvent): Either<CallFilterError, OfflineClassifierState> =
    when (event) {
        is OfflineClassifierEvent.ListenTimeout -> onListenTimeout(event.listenedMs)
        is OfflineClassifierEvent.TranscriptHeard -> onTranscriptHeard(event.rawText, event.listenedMs)
    }

private fun onListenTimeout(listenedMs: Long): Either<CallFilterError, OfflineClassifierState> =
    when {
        listenedMs < 0 -> invalidListenDuration(listenedMs)
        listenedMs >= CLASSIFIER_UNCLEAR_TIMEOUT_MS -> decided(CLASSIFIER_UNCLEAR_DEFAULT).right()
        else -> OfflineClassifierState.Listening.right()
    }

private fun onTranscriptHeard(
    rawText: String,
    listenedMs: Long,
): Either<CallFilterError, OfflineClassifierState> =
    when {
        listenedMs < 0 -> invalidListenDuration(listenedMs)
        rawText.isBlank() -> OfflineClassifierState.Listening.right()
        else -> classifyHeard(rawText, listenedMs)
    }

private fun classifyHeard(
    rawText: String,
    listenedMs: Long,
): Either<CallFilterError, OfflineClassifierState> =
    classifyTranscriptText(rawText).fold(
        {
            when {
                listenedMs >= CLASSIFIER_UNCLEAR_TIMEOUT_MS -> {
                    decided(CLASSIFIER_UNCLEAR_DEFAULT).right()
                }

                else -> {
                    OfflineClassifierState.Listening.right()
                }
            }
        },
        { decision -> decided(decision).right() },
    )

private fun decided(decision: CallDecision): OfflineClassifierState = OfflineClassifierState.Decided(decision)

private fun invalidListenDuration(listenedMs: Long): Either<CallFilterError, OfflineClassifierState> =
    CallFilterError
        .InvalidClassifierListen("listened duration $listenedMs ms must be non-negative")
        .left()
