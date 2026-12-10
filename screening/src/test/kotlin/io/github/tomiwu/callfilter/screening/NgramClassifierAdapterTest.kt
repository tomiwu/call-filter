package io.github.tomiwu.callfilter.screening

import arrow.core.Either
import arrow.core.Some
import arrow.core.getOrElse
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.CallerAssessment
import io.github.tomiwu.callfilter.core.CallerCategory
import io.github.tomiwu.callfilter.core.NoteSlots
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException

class NgramClassifierAdapterTest {
    private fun resource(name: String): ByteArray =
        NgramClassifierAdapterTest::class.java.getResourceAsStream("/$name")?.use { it.readBytes() }
            ?: fail("test resource $name is missing")

    private val modelBytes = resource("callerclf.bin")

    private fun golden(): List<List<String>> =
        String(resource("golden.tsv"), Charsets.UTF_8)
            .split('\n')
            .filter { it.isNotEmpty() }
            .map { it.split('\t', limit = CELLS) }

    private fun assessment(result: Either<CallFilterError, CallerAssessment>): CallerAssessment =
        result.getOrElse { fail("classify must work: ${it.message}") }

    @Test
    fun `each golden line gets the top category of Python`() {
        val adapter = NgramClassifierAdapter({ modelBytes })
        golden().forEach { cells ->
            assertEquals(cells[0], assessment(adapter.classify(cells.last())).category.key, "line: ${cells.last()}")
        }
    }

    @Test
    fun `the confidence and the margin come from the probabilities`() {
        val adapter = NgramClassifierAdapter({ modelBytes })
        val cells = golden()[2]
        val probabilities = cells.subList(1, CELLS - 1).map { it.toDouble() }.sortedDescending()
        val result = assessment(adapter.classify(cells.last()))
        assertEquals(CallerCategory.BankFraud, result.category)
        assertEquals(probabilities[0], result.confidence, TOLERANCE)
        assertEquals(probabilities[0] - probabilities[1], result.margin, TOLERANCE)
    }

    @Test
    fun `the model is read once for all calls`() {
        var reads = 0
        val adapter = NgramClassifierAdapter({ modelBytes.also { reads++ } })
        repeat(3) { adapter.classify("dzień dobry dzwonię z banku") }
        assertEquals(1, reads)
    }

    @Test
    fun `the model is not read before the first call`() {
        var reads = 0
        NgramClassifierAdapter({ modelBytes.also { reads++ } })
        assertEquals(0, reads)
    }

    @Test
    fun `the slots come from the extractor and are empty by default`() {
        val slots = NoteSlots.EMPTY.copy(name = Some("Invented"))
        assertEquals(slots, assessment(NgramClassifierAdapter({ modelBytes }, { slots }).classify("halo")).slots)
        assertEquals(NoteSlots.EMPTY, assessment(NgramClassifierAdapter({ modelBytes }).classify("halo")).slots)
    }

    @Test
    fun `the extractor gets the text of the caller`() {
        var seen = ""
        NgramClassifierAdapter({ modelBytes }, { text -> NoteSlots.EMPTY.also { seen = text } }).classify("moja paczka")
        assertEquals("moja paczka", seen)
    }

    @Test
    fun `a corrupt model file gives a typed error on each call`() {
        val adapter = NgramClassifierAdapter({ ByteArray(MODEL_HEADER_TOO_SHORT) })
        repeat(2) {
            val result = adapter.classify("halo")
            assertTrue(result is Either.Left && result.value is CallFilterError.InvalidModelFile, "got $result")
        }
    }

    @Test
    fun `a model that cannot be read gives a typed error and does not throw`() {
        val adapter = NgramClassifierAdapter({ throw FileNotFoundException("callerclf.bin") })
        val result = adapter.classify("halo")
        assertTrue(result is Either.Left && result.value is CallFilterError.Unexpected, "got $result")
    }

    @Test
    fun `fromAssets reads the asset callerclf dot bin`() {
        var asked = ""
        val adapter =
            NgramClassifierAdapter.fromAssets({ name ->
                asked = name
                ByteArrayInputStream(modelBytes)
            })
        assertEquals(CallerCategory.BankFraud, assessment(adapter.classify(golden()[2].last())).category)
        assertEquals("callerclf.bin", asked)
    }

    @Test
    fun `fromAssets reports a missing asset as a typed error`() {
        val adapter = NgramClassifierAdapter.fromAssets({ throw FileNotFoundException(it) })
        assertTrue(adapter.classify("halo") is Either.Left)
    }

    private companion object {
        const val CELLS = 9
        const val TOLERANCE = 1e-4
        const val MODEL_HEADER_TOO_SHORT = 5
    }
}
