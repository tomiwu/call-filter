package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.Some
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test

class NgramModelTest {
    /** A model with 16 buckets, so that each feature hits one. The expected values come from `clf_model.py`. */
    private val denseParts =
        ModelParts(
            scale = listOf(0.05f, 0.04f),
            buckets = (0 until BUCKETS).toList(),
            idfBits = (0 until BUCKETS).map { if (it == 3) ModelParts.HALF_TWO else ModelParts.HALF_ONE },
            weights =
                (0 until BUCKETS).flatMap { row ->
                    (0 until 2).map { k -> (((row * 7 + k * 3) % 21) - 10).toByte() }
                },
        )

    private fun model(parts: ModelParts = denseParts): NgramModel =
        parseNgramModel(modelBytes(parts)).fold({ fail("model must parse: ${it.message}") }, { it })

    private fun assertCorrupt(parts: ModelParts) {
        val result = parseNgramModel(modelBytes(parts))
        assertTrue(result is Either.Left && result.value is CallFilterError.InvalidModelFile, "got $result")
    }

    private fun assertProbabilities(
        expected: List<Double>,
        actual: List<Double>,
    ) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (e, a) -> assertEquals(e, a, EPSILON) }
    }

    @Test
    fun `a valid file gives the classes, the seed and the hash bits`() {
        val parsed = model()
        assertEquals(listOf(CallerCategory.Courier, CallerCategory.Other), parsed.categories)
        assertEquals(listOf("courier", "other"), parsed.classKeys)
        assertEquals(4, parsed.hashBits)
    }

    @Test
    fun `probabilities of a text follow the Python reference`() {
        val parsed = model()
        assertProbabilities(listOf(0.46623281462233673, 0.5337671853776633), parsed.scoreNgram("ab cd"))
        assertProbabilities(listOf(0.4084818773395733, 0.5915181226604268), parsed.scoreNgram("dzień dobry"))
    }

    @Test
    fun `a text without features gets the probabilities of the bias`() {
        val expected = listOf(0.5498339980501348, 0.4501660019498652)
        assertProbabilities(expected, model().scoreNgram(""))
        assertProbabilities(expected, model().scoreNgram("123"))
    }

    @Test
    fun `a bucket that is not in the file is skipped`() {
        val sparse =
            model(
                denseParts.copy(
                    buckets = listOf(0),
                    idfBits = listOf(ModelParts.HALF_ONE),
                    weights = listOf(1, 2),
                ),
            )
        val probabilities = sparse.scoreNgram("zażółć gęślą jaźń")
        assertEquals(1.0, probabilities.sum(), EPSILON)
    }

    @Test
    fun `assess gives the top category, the confidence, the margin and the slots`() {
        val slots = NoteSlots.EMPTY.copy(name = Some("Invented"))
        val assessment = model().assess("ab cd", slots)
        assertEquals(CallerCategory.Other, assessment.category)
        assertEquals(0.5337671853776633, assessment.confidence, EPSILON)
        assertEquals(0.5337671853776633 - 0.46623281462233673, assessment.margin, EPSILON)
        assertEquals(slots, assessment.slots)
    }

    @Test
    fun `a file that is too short is corrupt`() {
        assertTrue(parseNgramModel(ByteArray(3)) is Either.Left)
        assertTrue(parseNgramModel(ByteArray(0)) is Either.Left)
    }

    @Test
    fun `a wrong magic or version is corrupt`() {
        assertCorrupt(denseParts.copy(magic = "XCLF"))
        assertCorrupt(denseParts.copy(version = 2))
    }

    @Test
    fun `a wrong size is corrupt`() {
        val bytes = modelBytes(denseParts)
        assertTrue(parseNgramModel(bytes.copyOf(bytes.size - 1)) is Either.Left)
        assertTrue(parseNgramModel(bytes.copyOf(bytes.size + 1)) is Either.Left)
    }

    @Test
    fun `a file that ends inside the class names is corrupt`() {
        val bytes = modelBytes(denseParts)
        assertTrue(parseNgramModel(bytes.copyOf(HEADER_SIZE + 3)) is Either.Left)
        assertTrue(parseNgramModel(bytes.copyOf(HEADER_SIZE)) is Either.Left)
    }

    @Test
    fun `class names must be known, different, and at least two`() {
        assertCorrupt(denseParts.copy(classes = listOf("courier", "unknown")))
        assertCorrupt(denseParts.copy(classes = listOf("courier", "courier")))
        assertCorrupt(
            denseParts.copy(
                classes = listOf("courier"),
                scale = listOf(1f),
                bias = listOf(0f),
                weights = List(BUCKETS) { 1 },
            ),
        )
    }

    @Test
    fun `a class name that is not UTF-8 is corrupt`() {
        val bytes = modelBytes(denseParts.copy(classes = listOf("courier", "other")))
        val patched = bytes.copyOf().also { it[HEADER_SIZE + 1] = 0xFF.toByte() }
        assertTrue(parseNgramModel(patched) is Either.Left)
    }

    @Test
    fun `hash bits must be between 1 and 24`() {
        assertCorrupt(denseParts.copy(hashBits = 0))
        assertCorrupt(denseParts.copy(hashBits = 25))
    }

    @Test
    fun `buckets must be ascending and inside the hash space`() {
        assertCorrupt(denseParts.copy(buckets = listOf(0, 2, 1) + (3 until BUCKETS)))
        assertCorrupt(denseParts.copy(buckets = listOf(0, 1, 1) + (3 until BUCKETS)))
        assertCorrupt(denseParts.copy(buckets = (0 until BUCKETS - 1).toList() + BUCKETS))
        assertCorrupt(denseParts.copy(buckets = listOf(-1) + (1 until BUCKETS)))
    }

    @Test
    fun `numbers that are not finite are corrupt`() {
        assertCorrupt(denseParts.copy(scale = listOf(Float.NaN, 1f)))
        assertCorrupt(denseParts.copy(bias = listOf(0f, Float.POSITIVE_INFINITY)))
        assertCorrupt(denseParts.copy(idfBits = listOf(0x7C00) + denseParts.idfBits.drop(1)))
    }

    private companion object {
        const val BUCKETS = 16
        const val HEADER_SIZE = 16
        const val EPSILON = 1e-9
    }
}
