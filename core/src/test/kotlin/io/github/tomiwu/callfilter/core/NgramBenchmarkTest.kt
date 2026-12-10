package io.github.tomiwu.callfilter.core

import arrow.core.getOrElse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * Micro-benchmark of the Tier A runtime. It is not a CI gate: it checks no time limit.
 * It prints the model parse time, and the median and p95 time of one line, to the test log.
 */
class NgramBenchmarkTest {
    private fun resource(name: String): ByteArray =
        NgramBenchmarkTest::class.java.getResourceAsStream("/$name")?.use { it.readBytes() }
            ?: fail("test resource $name is missing")

    private fun texts(): List<String> =
        String(resource("golden.tsv"), Charsets.UTF_8)
            .split('\n')
            .filter { it.isNotEmpty() }
            .map { it.split('\t', limit = CELLS).last() }

    @Test
    fun `print the parse time and the median and p95 time per line`() {
        val bytes = resource("callerclf.bin")
        val model = parseNgramModel(bytes).getOrElse { fail("model must parse") }
        val texts = texts()
        repeat(WARM_UP_ROUNDS) { texts.forEach { model.scoreNgram(it) } }
        val micros = (0 until ROUNDS).flatMap { texts.map { timeMicros { model.scoreNgram(it) } } }
        val parseMicros = (0 until PARSE_RUNS).map { timeMicros { parseNgramModel(bytes) } }
        val report = ngramBenchmarkReport(parseMicros, micros)
        System.out.println(report)
        assertEquals(ROUNDS * texts.size, micros.size)
    }

    /** The sink keeps the JIT from removing the work. */
    private val sink = AtomicInteger()

    private fun <A : Any> timeMicros(block: () -> A): Double {
        val start = System.nanoTime()
        val result = block()
        val elapsed = System.nanoTime() - start
        sink.addAndGet(result.hashCode())
        return elapsed / NANOS_PER_MICRO
    }

    private companion object {
        const val CELLS = 9
        const val WARM_UP_ROUNDS = 20
        const val ROUNDS = 20
        const val PARSE_RUNS = 10
        const val NANOS_PER_MICRO = 1000.0
    }
}

fun percentile(
    sortedValues: List<Double>,
    fraction: Double,
): Double = sortedValues[((sortedValues.size - 1) * fraction).toInt()]

fun ngramBenchmarkReport(
    parseMicros: List<Double>,
    lineMicros: List<Double>,
): String {
    val parse = parseMicros.sorted()
    val lines = lineMicros.sorted()
    return "NGRAM-BENCHMARK model parse median %.2f ms; %d lines: median %.1f us, p95 %.1f us, max %.1f us".format(
        percentile(parse, 0.5) / 1000.0,
        lines.size,
        percentile(lines, 0.5),
        percentile(lines, 0.95),
        lines.last(),
    )
}
