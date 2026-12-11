package io.github.tomiwu.callfilter.core

import arrow.core.Either

/** The state of one listen: when the answer began, the text of the first answer and the partial results. */
internal data class Listen(
    val startedMs: Long,
    val before: String,
    val history: List<CallerAssessment>,
    val asked: Boolean,
)

/** One result of the speech-to-text: the text of both answers, whether the answer ended, and the time. */
internal data class Arrival(
    val text: String,
    val ended: Boolean,
    val atMs: Long,
)

internal sealed interface ListenStep {
    data class Continue(
        val listen: Listen,
    ) : ListenStep

    data class Done(
        val result: Either<CallFilterError, Heard>,
    ) : ListenStep
}

internal fun arrivalOf(
    atMs: Long,
    listen: Listen,
    event: SpeechEvent,
): Arrival =
    when (event) {
        is SpeechEvent.Partial -> Arrival(joinAnswers(listen.before, event.text), budgetEnded(atMs, listen), atMs)
        is SpeechEvent.Final -> Arrival(joinAnswers(listen.before, event.text), true, atMs)
    }

internal fun budgetEnded(
    atMs: Long,
    listen: Listen,
): Boolean = atMs - listen.startedMs >= LISTEN_BUDGET_MS

internal fun joinAnswers(
    first: String,
    second: String,
): String = listOf(first, second).filter { it.isNotBlank() }.joinToString(" ")

/** The call decision that an end step stands for. AskAgain never ends a listen, so it maps like PassUnclear. */
internal fun DecisionStep.toDecision(): CallDecision =
    when (this) {
        is DecisionStep.Drop -> CallDecision.Drop(category)
        is DecisionStep.Pass -> CallDecision.Pass(reason)
        else -> CallDecision.Pass(PassReason.Unclear)
    }
