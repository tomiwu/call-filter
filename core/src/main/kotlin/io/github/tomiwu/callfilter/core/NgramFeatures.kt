package io.github.tomiwu.callfilter.core

/*
 * Tier A feature rules. They must stay the same as `features` and `bucket` in `scripts/ml/clf_model.py`
 * (ADR 0008, "Tier A runtime"). The parity test checks this with `scripts/ml/model/golden.tsv`.
 */

private val LETTER_RUN = Regex("\\p{L}+")
private const val MIN_GRAM = 3
private const val MAX_GRAM = 5
private const val FNV_PRIME = 16777619
private const val BYTE_MASK = 0xFF
private const val FOLD_SHIFT = 16

/** Maximal runs of letters in the lower-cased [text]. Other characters, also digits, split tokens. */
internal fun ngramTokens(text: String): List<String> = LETTER_RUN.findAll(text.lowercase()).map { it.value }.toList()

/** Word 1-grams, word 2-grams, and character 3-5-grams of each word with `<` and `>` around it. */
fun ngramFeatures(text: String): List<String> =
    ngramTokens(text).let { words ->
        words.map { "w:$it" } + words.zipWithNext { a, b -> "b:$a $b" } + words.flatMap(::charGrams)
    }

private fun charGrams(word: String): List<String> =
    "<$word>".codePoints().toArray().let { points ->
        (MIN_GRAM..MAX_GRAM).flatMap { size ->
            (0..points.size - size).map { start -> "c:" + String(points, start, size) }
        }
    }

/** FNV-1a (32 bit, start value [seed]) over the UTF-8 bytes of [feature], folded with `h ^ (h >>> 16)`, masked. */
fun ngramBucket(
    feature: String,
    seed: Int,
    hashBits: Int,
): Int =
    feature
        .toByteArray(Charsets.UTF_8)
        .fold(seed) { h, byte -> (h xor (byte.toInt() and BYTE_MASK)) * FNV_PRIME }
        .let { hash -> (hash xor (hash ushr FOLD_SHIFT)) and ((1 shl hashBits) - 1) }
