package io.github.tomiwu.callfilter.core

import java.util.Arrays
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * The numbers of the model file. The arrays never change after the parse.
 * [buckets] is strictly ascending. Row `r` of [weights] holds the int8 weights of bucket `buckets[r]`, one per class.
 */
internal class NgramTables(
    val scale: DoubleArray,
    val bias: DoubleArray,
    val buckets: IntArray,
    val idf: DoubleArray,
    val weights: ByteArray,
)

/** The Tier A model of ADR 0008, read from `callerclf.bin` by [parseNgramModel]. */
class NgramModel internal constructor(
    val categories: List<CallerCategory>,
    val seed: Int,
    val hashBits: Int,
    internal val tables: NgramTables,
) {
    /** The class names of the model file, in the order of the probabilities. */
    val classKeys: List<String> get() = categories.map { it.key }

    /** The probability of each class, in the order of [categories]. The same rules as `clf_model.py`. */
    fun scoreNgram(text: String): List<Double> = softmax(logits(unitVector(text)))

    /** The top class of [text] with its probability and its margin. [slots] come from the slot extractors. */
    fun assess(
        text: String,
        slots: NoteSlots,
    ): CallerAssessment =
        scoreNgram(text).withIndex().sortedByDescending { it.value }.let { ranked ->
            CallerAssessment(categories[ranked[0].index], ranked[0].value, ranked[0].value - ranked[1].value, slots)
        }

    /** Rows of the known buckets with the weight `(1 + ln count) * idf`. */
    private fun knownRows(text: String): List<Pair<Int, Double>> =
        ngramFeatures(text)
            .groupingBy { ngramBucket(it, seed, hashBits) }
            .eachCount()
            .entries
            .map { (bucket, count) -> Arrays.binarySearch(tables.buckets, bucket) to count }
            .filter { (row, _) -> row >= 0 }
            .map { (row, count) -> row to (1.0 + ln(count.toDouble())) * tables.idf[row] }

    /** The weights of [knownRows] scaled to unit length (L2). No known bucket gives an empty vector. */
    private fun unitVector(text: String): List<Pair<Int, Double>> =
        knownRows(text).let { raw ->
            sqrt(raw.sumOf { (_, value) -> value * value }).let { norm ->
                raw.filter { norm > 0.0 }.map { (row, value) -> row to value / norm }
            }
        }

    private fun logits(vector: List<Pair<Int, Double>>): List<Double> =
        categories.indices.map { k ->
            tables.bias[k] +
                tables.scale[k] * vector.sumOf { (row, value) -> value * tables.weights[row * categories.size + k] }
        }
}

private fun softmax(logits: List<Double>): List<Double> =
    logits.max().let { top ->
        logits.map { exp(it - top) }.let { exps -> exps.sum().let { total -> exps.map { it / total } } }
    }
