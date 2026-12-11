package io.github.tomiwu.callfilter.screening

import arrow.core.getOrElse
import io.github.tomiwu.callfilter.core.CallerAssessment
import io.github.tomiwu.callfilter.core.DecisionStep
import io.github.tomiwu.callfilter.core.UnclearSetting
import io.github.tomiwu.callfilter.core.decideAssessment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The caller lines of the emulator harness (`scripts/e2e/scenarios.tsv`) go through the real model and the
 * decision policy. This does not replace the emulator run (Vosk may write other words than these lines),
 * but it fails when the model and the expected result of a row do not fit together.
 */
class E2eLinesTest {
    private val adapter =
        NgramClassifierAdapter({
            E2eLinesTest::class.java.getResourceAsStream("/callerclf.bin")?.use { it.readBytes() }
                ?: fail("test resource callerclf.bin is missing")
        })

    private fun rows(): List<List<String>> =
        File("../scripts/e2e/scenarios.tsv")
            .readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { it.split('\t') }

    private fun assess(text: String): CallerAssessment = adapter.classify(text).getOrElse { fail(it.message) }

    private fun firstStep(text: String): DecisionStep = decideAssessment(assess(text), false, UnclearSetting.Pass)

    private fun line(name: String): String =
        rows().firstOrNull { it[0] == name }?.get(AFTER_COLUMN) ?: fail("no row $name in scenarios.tsv")

    @Test
    fun `a courier line passes at once`() {
        assertTrue(firstStep(line("courier")) is DecisionStep.Pass)
    }

    @Test
    fun `a finance line drops at once`() {
        assertTrue(firstStep(line("sales_finance")) is DecisionStep.Drop)
    }

    @Test
    fun `a bank fraud line drops at once`() {
        assertTrue(firstStep(line("bank_fraud")) is DecisionStep.Drop)
    }

    @Test
    fun `an unclear line asks again and the same line again passes`() {
        val text = line("unclear_ask")

        assertEquals(DecisionStep.AskAgain, firstStep(text))
        assertTrue(passes(decideAssessment(assess("$text $text"), true, UnclearSetting.Pass)))
    }

    /** After the ask a call passes as the class Other or as unclear. */
    private fun passes(step: DecisionStep): Boolean = step == DecisionStep.PassUnclear || step is DecisionStep.Pass

    @Test
    fun `each line with a drop or pass row gives a step of that kind`() {
        rows()
            .filter { it[EXPECT_COLUMN] in setOf("drop", "pass") && it[AFTER_COLUMN] != "-" }
            .forEach { row ->
                val step = firstStep(row[AFTER_COLUMN])
                val kind =
                    if (step is DecisionStep.Drop) {
                        "drop"
                    } else if (step is DecisionStep.Pass) {
                        "pass"
                    } else {
                        "other"
                    }
                assertEquals(row[EXPECT_COLUMN], kind, "row ${row[0]}")
            }
    }

    private companion object {
        const val AFTER_COLUMN = 5
        const val EXPECT_COLUMN = 6
    }
}
