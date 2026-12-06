package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right

const val SILENCE_WINDOW_MIN_MS: Long = 1_000
const val SILENCE_WINDOW_MAX_MS: Long = 3_000

fun silenceWindowDecision(
    requiredSilenceMs: Long,
    events: List<PostAnswerTimingEvent>,
): Either<CallFilterError, SilenceWindowOutcome> =
    when {
        requiredSilenceMs < SILENCE_WINDOW_MIN_MS || requiredSilenceMs > SILENCE_WINDOW_MAX_MS -> {
            invalidRequiredSilence(requiredSilenceMs).left()
        }

        else -> {
            walkSilenceWindow(requiredSilenceMs, events, accumulatedSilenceMs = 0L)
        }
    }

private fun invalidRequiredSilence(requiredSilenceMs: Long): CallFilterError.InvalidSilenceWindow =
    CallFilterError.InvalidSilenceWindow(
        "required silence $requiredSilenceMs ms outside $SILENCE_WINDOW_MIN_MS..$SILENCE_WINDOW_MAX_MS",
    )

private fun walkSilenceWindow(
    requiredSilenceMs: Long,
    remainingEvents: List<PostAnswerTimingEvent>,
    accumulatedSilenceMs: Long,
): Either<CallFilterError, SilenceWindowOutcome> =
    when {
        accumulatedSilenceMs >= requiredSilenceMs -> {
            SilenceWindowOutcome.PlayGreeting.right()
        }

        remainingEvents.isEmpty() -> {
            insufficientSilence(accumulatedSilenceMs, requiredSilenceMs).left()
        }

        else -> {
            applyTimingEvent(requiredSilenceMs, remainingEvents.first(), remainingEvents.drop(1), accumulatedSilenceMs)
        }
    }

private fun insufficientSilence(
    accumulatedSilenceMs: Long,
    requiredSilenceMs: Long,
): CallFilterError.InvalidSilenceWindow =
    CallFilterError.InvalidSilenceWindow(
        "insufficient silence ${accumulatedSilenceMs}ms for required $requiredSilenceMs ms",
    )

private fun applyTimingEvent(
    requiredSilenceMs: Long,
    event: PostAnswerTimingEvent,
    tail: List<PostAnswerTimingEvent>,
    accumulatedSilenceMs: Long,
): Either<CallFilterError, SilenceWindowOutcome> =
    when (event) {
        is PostAnswerTimingEvent.Silence -> {
            afterSilenceChunk(requiredSilenceMs, event.durationMs, tail, accumulatedSilenceMs)
        }

        is PostAnswerTimingEvent.RemoteSpeech -> {
            afterRemoteSpeech(requiredSilenceMs, event.pattern, tail)
        }
    }

private fun afterSilenceChunk(
    requiredSilenceMs: Long,
    durationMs: Long,
    tail: List<PostAnswerTimingEvent>,
    accumulatedSilenceMs: Long,
): Either<CallFilterError, SilenceWindowOutcome> =
    when {
        durationMs < 0 -> {
            CallFilterError
                .InvalidSilenceWindow("silence duration $durationMs ms must be non-negative")
                .left()
        }

        else -> {
            walkSilenceWindow(requiredSilenceMs, tail, accumulatedSilenceMs + durationMs)
        }
    }

private fun afterRemoteSpeech(
    requiredSilenceMs: Long,
    pattern: RemoteSpeechPattern,
    tail: List<PostAnswerTimingEvent>,
): Either<CallFilterError, SilenceWindowOutcome> =
    when (pattern) {
        RemoteSpeechPattern.ObviousAutoDialer -> {
            SilenceWindowOutcome.DropObviousRobocall.right()
        }

        RemoteSpeechPattern.Other -> {
            walkSilenceWindow(requiredSilenceMs, tail, accumulatedSilenceMs = 0L)
        }
    }
