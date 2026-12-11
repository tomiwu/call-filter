package io.github.tomiwu.callfilter.core

import arrow.core.Option
import java.util.Locale

/*
 * Polish text tools for the call note (ADR 0008). Vosk writes lower case words, numbers as words,
 * and no punctuation. All functions here are pure.
 */

private val SPACES = Regex("\\s+")
private const val MIN_PARCEL_DIGITS = 4
private const val MAX_PARCEL_DIGITS = 30
private const val MIN_NUMBER_DIGITS = 7
private const val MAX_NUMBER_DIGITS = 12
private val PARCEL_RUN = MIN_PARCEL_DIGITS..MAX_PARCEL_DIGITS
private val CALLBACK_RUN = MIN_NUMBER_DIGITS..MAX_NUMBER_DIGITS

private val DIGIT_WORDS: Map<String, Char> =
    mapOf(
        "zero" to '0',
        "jeden" to '1',
        "dwa" to '2',
        "dwie" to '2',
        "trzy" to '3',
        "cztery" to '4',
        "pięć" to '5',
        "sześć" to '6',
        "siedem" to '7',
        "osiem" to '8',
        "dziewięć" to '9',
    )

/** Lower case, trim, collapse spaces. Nothing else changes: Vosk output has no punctuation. */
fun normalizeSttText(raw: String): String = raw.lowercase(Locale.ROOT).trim().replace(SPACES, " ")

/** The words of [text] after [normalizeSttText]. */
internal fun sttTokens(text: String): List<String> = normalizeSttText(text).split(' ').filter { it.isNotEmpty() }

/** The word at [index], or an empty word when the text is shorter. */
internal fun wordAt(
    tokens: List<String>,
    index: Int,
): String = tokens.getOrElse(index) { "" }

/**
 * The digits that Vosk wrote as words.
 * [parcel] is the longest run of 4 to 30 digit words that is not a callback number. [callbackNumber] is the
 * longest run of 7 to 12 digit words. On a tie, the first run wins.
 */
data class DigitRuns(
    val parcel: Option<String>,
    val callbackNumber: Option<String>,
)

/** Finds the parcel or order number and the callback number in [text]. */
fun parseDigitWords(text: String): DigitRuns =
    digitRuns(sttTokens(text)).let { runs ->
        DigitRuns(
            parcel = longestRun(runs.filter { it.length !in CALLBACK_RUN }, PARCEL_RUN),
            callbackNumber = longestRun(runs, CALLBACK_RUN),
        )
    }

private fun digitRuns(tokens: List<String>): List<String> =
    tokens
        .fold(listOf("")) { runs, token ->
            Option.fromNullable(DIGIT_WORDS[token]).fold(
                { runs + "" },
                { digit -> runs.dropLast(1) + (runs.last() + digit) },
            )
        }.filter { it.isNotEmpty() }

private fun longestRun(
    runs: List<String>,
    lengths: IntRange,
): Option<String> = Option.fromNullable(runs.filter { it.length in lengths }.maxByOrNull { it.length })

internal fun twoDigits(value: Int): String = value.toString().padStart(2, '0')
