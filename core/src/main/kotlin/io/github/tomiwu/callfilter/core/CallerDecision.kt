package io.github.tomiwu.callfilter.core

/** The drop rule needs at least this probability. */
const val DROP_MIN_CONFIDENCE: Double = 0.85

/** The drop rule needs at least this gap between the first and the second probability. */
const val DROP_MIN_MARGIN: Double = 0.20

/** The pass rule needs at least this probability. */
const val PASS_MIN_CONFIDENCE: Double = 0.50

/** An early decision needs this probability in each of the last partial results. */
const val EARLY_MIN_CONFIDENCE: Double = 0.92

/** An early decision needs this many partial results in a row for the same class. */
const val EARLY_MIN_PARTIALS: Int = 2

/** An early decision needs at least this many words. */
const val EARLY_MIN_WORDS: Int = 5

/** The setting "Unclear calls": what happens to a call that is still unclear after the ask. */
enum class UnclearSetting {
    Pass,
    Drop,
}

/** The next step after one assessment. */
sealed interface DecisionStep {
    /** Drop the call. */
    data class Drop(
        val category: SalesCategory,
    ) : DecisionStep

    /** Let the call pass. */
    data class Pass(
        val reason: PassReason,
    ) : DecisionStep

    /** Play the "ask again" clip and classify the joined text of both answers. */
    data object AskAgain : DecisionStep

    /** The call is still unclear after the ask. The setting is Pass, so the call passes. */
    data object PassUnclear : DecisionStep
}

/** The one place that maps a category onto the old types: a sales category or a pass reason. */
private val LEGACY_OUTCOMES: Map<CallerCategory, DecisionStep> =
    mapOf(
        CallerCategory.Courier to DecisionStep.Pass(PassReason.Courier),
        CallerCategory.KnownPerson to DecisionStep.Pass(PassReason.NewNumber),
        CallerCategory.ClinicOrOffice to DecisionStep.Pass(PassReason.ClinicOrOffice),
        CallerCategory.Marketing to DecisionStep.Drop(SalesCategory.Marketing),
        CallerCategory.Finance to DecisionStep.Drop(SalesCategory.Finance),
        CallerCategory.BankFraud to DecisionStep.Drop(SalesCategory.BankFraud),
        CallerCategory.Other to DecisionStep.Pass(PassReason.Other),
    )

internal fun legacyOutcome(category: CallerCategory): DecisionStep =
    LEGACY_OUTCOMES.getOrElse(category) { DecisionStep.Pass(PassReason.Other) }

private fun hasDropStrength(assessment: CallerAssessment): Boolean =
    assessment.confidence >= DROP_MIN_CONFIDENCE && assessment.margin >= DROP_MIN_MARGIN

private fun isSureDrop(assessment: CallerAssessment): Boolean =
    assessment.category.isDropClass() && hasDropStrength(assessment)

private fun isSurePass(assessment: CallerAssessment): Boolean =
    assessment.category.isPassClass() && assessment.confidence >= PASS_MIN_CONFIDENCE

internal fun isSure(assessment: CallerAssessment): Boolean = isSureDrop(assessment) || isSurePass(assessment)

private fun afterAsk(
    assessment: CallerAssessment,
    unclearSetting: UnclearSetting,
): DecisionStep =
    when {
        assessment.category == CallerCategory.Other -> legacyOutcome(assessment.category)
        unclearSetting == UnclearSetting.Drop -> DecisionStep.Drop(SalesCategory.Unclear)
        else -> DecisionStep.PassUnclear
    }

/**
 * The decision policy of ADR 0008.
 * 1. Drop: a drop class with enough probability and margin.
 * 2. Pass: a pass class with enough probability.
 * 3. Otherwise ask once ([askedAlready] is false).
 * 4. Still unclear after the ask: the class Other passes. Any other result follows [unclearSetting].
 */
fun decideAssessment(
    assessment: CallerAssessment,
    askedAlready: Boolean,
    unclearSetting: UnclearSetting,
): DecisionStep =
    when {
        isSure(assessment) -> legacyOutcome(assessment.category)
        !askedAlready -> DecisionStep.AskAgain
        else -> afterAsk(assessment, unclearSetting)
    }
