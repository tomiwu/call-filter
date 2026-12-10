package io.github.tomiwu.callfilter.core

import arrow.core.getOrElse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test

/** Issue #63: the Kotlin reader gives the probabilities of Python (`scripts/ml/model/golden.tsv`). */
class NgramParityTest {
    private data class GoldenLine(
        val topClass: String,
        val probabilities: List<Double>,
        val text: String,
    )

    private fun resource(name: String): ByteArray =
        NgramParityTest::class.java.getResourceAsStream("/$name")?.use { it.readBytes() }
            ?: fail("test resource $name is missing")

    private fun goldenLines(): List<GoldenLine> =
        String(resource("golden.tsv"), Charsets.UTF_8)
            .split('\n')
            .filter { it.isNotEmpty() }
            .map { line ->
                val cells = line.split('\t', limit = CELLS)
                GoldenLine(cells[0], cells.subList(1, CELLS - 1).map { it.toDouble() }, cells[CELLS - 1])
            }

    private val model = parseNgramModel(resource("callerclf.bin")).getOrElse { fail("model must parse: ${it.message}") }

    @Test
    fun `the model file has the 7 classes of the ADR`() {
        assertEquals(
            listOf("courier", "known_person", "clinic_or_office", "marketing", "finance", "bank_fraud", "other"),
            model.classKeys,
        )
    }

    @Test
    fun `the golden file has the 200 lines of the export`() {
        assertEquals(GOLDEN_COUNT, goldenLines().size)
    }

    @Test
    fun `each golden line has the same top class and probabilities within 0 point 01`() {
        goldenLines().forEach { golden ->
            val probabilities = model.scoreNgram(golden.text)
            val top = model.classKeys[probabilities.indices.maxBy { probabilities[it] }]
            assertEquals(golden.topClass, top, "top class of: ${golden.text}")
            golden.probabilities.zip(probabilities).forEach { (expected, actual) ->
                assertEquals(expected, actual, TOLERANCE, "probability of: ${golden.text}")
            }
        }
    }

    @Test
    fun `the probabilities are even closer than the issue demands`() {
        val worst =
            goldenLines().maxOf { golden ->
                golden.probabilities.zip(model.scoreNgram(golden.text)).maxOf { (e, a) -> kotlin.math.abs(e - a) }
            }
        assertTrue(worst < EXPORT_PRECISION, "largest difference is $worst")
    }

    private companion object {
        const val CELLS = 9
        const val GOLDEN_COUNT = 200
        const val TOLERANCE = 0.01
        const val EXPORT_PRECISION = 1e-5
    }
}
