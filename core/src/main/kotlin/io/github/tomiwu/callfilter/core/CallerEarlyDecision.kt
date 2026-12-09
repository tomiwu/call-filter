package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Option
import arrow.core.Some

private fun isSureEarly(assessment: CallerAssessment): Boolean = assessment.confidence >= EARLY_MIN_CONFIDENCE

private fun isSureSameClass(partials: List<CallerAssessment>): Boolean =
    partials.all(::isSureEarly) && partials.map(CallerAssessment::category).distinct().size == 1

private fun isEarlyPair(partials: List<CallerAssessment>): Boolean =
    partials.size == EARLY_MIN_PARTIALS && isSureSameClass(partials)

/**
 * An early decision on partial results, oldest first. It needs the last [EARLY_MIN_PARTIALS] partials
 * with the same class and a probability of at least [EARLY_MIN_CONFIDENCE], and [wordCount] of
 * at least [EARLY_MIN_WORDS]. Then the drop and pass rules apply. No early ask and no early unclear.
 */
fun earlyDecision(
    history: List<CallerAssessment>,
    wordCount: Int,
): Option<DecisionStep> =
    when {
        wordCount < EARLY_MIN_WORDS -> None
        else -> earlyFromPartials(history.takeLast(EARLY_MIN_PARTIALS))
    }

private fun earlyFromPartials(partials: List<CallerAssessment>): Option<DecisionStep> =
    when {
        !isEarlyPair(partials) -> None
        else -> sureStepOrNone(partials.last())
    }

private fun sureStepOrNone(assessment: CallerAssessment): Option<DecisionStep> =
    if (isSure(assessment)) Some(legacyOutcome(assessment.category)) else None
