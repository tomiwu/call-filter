package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Some
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CallerDecisionTest {
    private fun assessment(
        category: CallerCategory,
        confidence: Double,
        margin: Double = 0.5,
    ): CallerAssessment = CallerAssessment(category, confidence, margin, NoteSlots.EMPTY)

    private fun decide(
        assessment: CallerAssessment,
        asked: Boolean = false,
        setting: UnclearSetting = UnclearSetting.Pass,
    ): DecisionStep = decideAssessment(assessment, asked, setting)

    @Test
    fun `thresholds have the ADR values`() {
        assertEquals(0.85, DROP_MIN_CONFIDENCE)
        assertEquals(0.20, DROP_MIN_MARGIN)
        assertEquals(0.50, PASS_MIN_CONFIDENCE)
    }

    @Test
    fun `a drop class drops at the confidence threshold`() {
        assertEquals(
            DecisionStep.Drop(SalesCategory.Marketing),
            decide(assessment(CallerCategory.Marketing, DROP_MIN_CONFIDENCE)),
        )
    }

    @Test
    fun `a drop class just under the confidence threshold asks again`() {
        assertEquals(
            DecisionStep.AskAgain,
            decide(assessment(CallerCategory.Marketing, 0.8499)),
        )
    }

    @Test
    fun `a drop class drops at the margin threshold`() {
        assertEquals(
            DecisionStep.Drop(SalesCategory.Finance),
            decide(assessment(CallerCategory.Finance, 0.95, DROP_MIN_MARGIN)),
        )
    }

    @Test
    fun `a drop class just under the margin threshold asks again`() {
        assertEquals(
            DecisionStep.AskAgain,
            decide(assessment(CallerCategory.BankFraud, 0.95, 0.1999)),
        )
    }

    @Test
    fun `each drop class maps onto a sales category`() {
        assertEquals(
            listOf(SalesCategory.Marketing, SalesCategory.Finance, SalesCategory.BankFraud).map(DecisionStep::Drop),
            listOf(CallerCategory.Marketing, CallerCategory.Finance, CallerCategory.BankFraud)
                .map { category -> decide(assessment(category, 0.99)) },
        )
    }

    @Test
    fun `a pass class passes at the confidence threshold`() {
        assertEquals(
            DecisionStep.Pass(PassReason.Courier),
            decide(assessment(CallerCategory.Courier, PASS_MIN_CONFIDENCE, 0.0)),
        )
    }

    @Test
    fun `a pass class just under the confidence threshold asks again`() {
        assertEquals(
            DecisionStep.AskAgain,
            decide(assessment(CallerCategory.Courier, 0.4999)),
        )
    }

    @Test
    fun `each pass class maps onto a pass reason`() {
        assertEquals(
            listOf(PassReason.Courier, PassReason.NewNumber, PassReason.ClinicOrOffice).map(DecisionStep::Pass),
            listOf(CallerCategory.Courier, CallerCategory.KnownPerson, CallerCategory.ClinicOrOffice)
                .map { category -> decide(assessment(category, 0.6)) },
        )
    }

    @Test
    fun `the other class asks once even when it is sure`() {
        assertEquals(DecisionStep.AskAgain, decide(assessment(CallerCategory.Other, 0.99)))
    }

    @Test
    fun `the other class passes after the ask for both settings`() {
        assertEquals(
            listOf(DecisionStep.Pass(PassReason.Other), DecisionStep.Pass(PassReason.Other)),
            UnclearSetting.entries.map { setting ->
                decide(assessment(CallerCategory.Other, 0.99), asked = true, setting = setting)
            },
        )
    }

    @Test
    fun `an unclear result passes after the ask when the setting is Pass`() {
        assertEquals(
            DecisionStep.PassUnclear,
            decide(assessment(CallerCategory.Marketing, 0.6, 0.1), asked = true, setting = UnclearSetting.Pass),
        )
    }

    @Test
    fun `an unclear result drops after the ask when the setting is Drop`() {
        assertEquals(
            DecisionStep.Drop(SalesCategory.Unclear),
            decide(assessment(CallerCategory.Courier, 0.3), asked = true, setting = UnclearSetting.Drop),
        )
    }

    @Test
    fun `the ask comes once then the call passes`() {
        val unclear = assessment(CallerCategory.Finance, 0.6, 0.1)
        assertEquals(
            listOf(DecisionStep.AskAgain, DecisionStep.PassUnclear),
            listOf(decide(unclear, asked = false), decide(unclear, asked = true)),
        )
    }

    @Test
    fun `a sure result after the ask decides without the unclear setting`() {
        assertEquals(
            DecisionStep.Drop(SalesCategory.Marketing),
            decide(assessment(CallerCategory.Marketing, 0.9), asked = true, setting = UnclearSetting.Pass),
        )
        assertEquals(
            DecisionStep.Pass(PassReason.Courier),
            decide(assessment(CallerCategory.Courier, 0.9), asked = true, setting = UnclearSetting.Drop),
        )
    }

    private val sureDrop = assessment(CallerCategory.Marketing, EARLY_MIN_CONFIDENCE)
    private val sureCourier = assessment(CallerCategory.Courier, EARLY_MIN_CONFIDENCE)

    @Test
    fun `the early rule has the ADR values`() {
        assertEquals(0.92, EARLY_MIN_CONFIDENCE)
        assertEquals(2, EARLY_MIN_PARTIALS)
        assertEquals(5, EARLY_MIN_WORDS)
    }

    @Test
    fun `two sure partials of one class and five words decide early`() {
        assertEquals(Some(DecisionStep.Drop(SalesCategory.Marketing)), earlyDecision(listOf(sureDrop, sureDrop), 5))
        assertEquals(Some(DecisionStep.Pass(PassReason.Courier)), earlyDecision(listOf(sureCourier, sureCourier), 5))
    }

    @Test
    fun `four words do not decide early`() {
        assertEquals(None, earlyDecision(listOf(sureDrop, sureDrop), 4))
    }

    @Test
    fun `one partial does not decide early`() {
        assertEquals(None, earlyDecision(listOf(sureDrop), 9))
        assertEquals(None, earlyDecision(emptyList(), 9))
    }

    @Test
    fun `a partial just under the early confidence does not decide early`() {
        val almost = assessment(CallerCategory.Marketing, 0.9199)
        assertEquals(None, earlyDecision(listOf(sureDrop, almost), 9))
        assertEquals(None, earlyDecision(listOf(almost, sureDrop), 9))
    }

    @Test
    fun `two partials of different classes do not decide early`() {
        assertEquals(None, earlyDecision(listOf(sureDrop, sureCourier), 9))
    }

    @Test
    fun `only the last two partials count`() {
        val weak = assessment(CallerCategory.Other, 0.3)
        assertEquals(
            Some(DecisionStep.Drop(SalesCategory.Marketing)),
            earlyDecision(listOf(weak, sureDrop, sureDrop), 9),
        )
        assertEquals(None, earlyDecision(listOf(sureDrop, sureDrop, weak), 9))
    }

    @Test
    fun `an early drop still needs the margin`() {
        val thin = assessment(CallerCategory.Marketing, 0.95, 0.1)
        assertEquals(None, earlyDecision(listOf(thin, thin), 9))
    }

    @Test
    fun `the other class never decides early`() {
        val other = assessment(CallerCategory.Other, 0.99)
        assertEquals(None, earlyDecision(listOf(other, other), 9))
    }

    @Test
    fun `the class sets split into pass and drop`() {
        assertEquals(
            listOf(CallerCategory.Courier, CallerCategory.KnownPerson, CallerCategory.ClinicOrOffice),
            CallerCategory.entries.filter(CallerCategory::isPassClass),
        )
        assertEquals(
            listOf(CallerCategory.Marketing, CallerCategory.Finance, CallerCategory.BankFraud),
            CallerCategory.entries.filter(CallerCategory::isDropClass),
        )
        assertEquals(7, CallerCategory.entries.size)
    }

    @Test
    fun `empty note slots hold no value`() {
        assertEquals(
            listOf(None, None, None, None, None, None),
            with(NoteSlots.EMPTY) { listOf(name, company, reason, parcel, callbackTime, callbackNumber) },
        )
    }
}
