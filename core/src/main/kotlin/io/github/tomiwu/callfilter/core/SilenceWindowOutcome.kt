package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.Option
import arrow.core.left
import arrow.core.none
import arrow.core.right
import arrow.core.some

/** Result of the post-answer silence window before the greeting plays. */
sealed interface SilenceWindowOutcome {
    data object PlayGreeting : SilenceWindowOutcome

    data object DropObviousRobocall : SilenceWindowOutcome
}

fun SilenceWindowOutcome.hangUpIfRobocall(): Option<CallDecision> =
    when (this) {
        SilenceWindowOutcome.PlayGreeting -> none()
        SilenceWindowOutcome.DropObviousRobocall -> CallDecision.Drop(SalesCategory.AutoDialer).some()
    }

/** Incremental silence window result after appending timing events. */
sealed interface SilenceWindowProgress {
    data object Waiting : SilenceWindowProgress

    data class Resolved(
        val outcome: SilenceWindowOutcome,
    ) : SilenceWindowProgress
}

private const val INSUFFICIENT_SILENCE_PREFIX: String = "insufficient silence"

fun silenceWindowAfterEvents(
    requiredSilenceMs: Long,
    events: List<PostAnswerTimingEvent>,
): Either<CallFilterError, SilenceWindowProgress> =
    silenceWindowDecision(requiredSilenceMs, events).fold(
        { error -> progressFromSilenceError(error) },
        { outcome -> SilenceWindowProgress.Resolved(outcome).right() },
    )

private fun progressFromSilenceError(error: CallFilterError): Either<CallFilterError, SilenceWindowProgress> =
    when (error) {
        is CallFilterError.InvalidSilenceWindow -> {
            when {
                error.reason.startsWith(INSUFFICIENT_SILENCE_PREFIX) -> {
                    SilenceWindowProgress.Waiting.right()
                }

                else -> {
                    error.left()
                }
            }
        }

        else -> {
            error.left()
        }
    }
