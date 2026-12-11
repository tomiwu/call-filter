package io.github.tomiwu.callfilter.core

import arrow.core.Option
import arrow.core.firstOrNone
import arrow.core.flatMap

private const val HOURS_PER_DAY = 24
private const val NOON = 12
private const val HALF_HOUR = 30
private const val TWENTY = 20
private const val MAX_UNIT = 4
private const val FIVE = 5

/** The hour and minute words of Polish speech, from the tables `hours.tsv` and `minutes.tsv`. */
data class ClockWords(
    val hours: Map<String, Int>,
    val minutes: Map<String, Int>,
)

/**
 * The first hour word of [text] as `HH:MM`. For example "o piętnastej" gives `15:00`, "o czternastej trzydzieści"
 * gives `14:30` and "o wpół do dziewiątej" gives `08:30`. Text without an hour word gives none.
 */
fun parseHourWords(
    text: String,
    clock: ClockWords,
): Option<String> =
    sttTokens(text).let { tokens ->
        tokens.indices
            .map { index -> clockAt(tokens, index, clock) }
            .firstOrNone { it.isSome() }
            .flatMap { it }
    }

private data class SpokenHour(
    val hour: Int,
    val words: Int,
)

private fun clockAt(
    tokens: List<String>,
    index: Int,
    clock: ClockWords,
): Option<String> =
    if (wordAt(tokens, index) == "wpół" && wordAt(tokens, index + 1) == "do") {
        spokenHourAt(tokens, index + 2, clock).map { spoken -> format(halfHourBefore(spoken.hour), HALF_HOUR) }
    } else {
        spokenHourAt(tokens, index, clock).map { spoken ->
            format(spoken.hour, minutesAt(tokens, index + spoken.words, clock))
        }
    }

private fun spokenHourAt(
    tokens: List<String>,
    index: Int,
    clock: ClockWords,
): Option<SpokenHour> =
    Option.fromNullable(clock.hours[wordAt(tokens, index)]).map { hour -> withUnit(tokens, index, hour, clock) }

/** "dwudziestej pierwszej" is 21, so a 20 can take a unit word from 1 to 4. */
private fun withUnit(
    tokens: List<String>,
    index: Int,
    hour: Int,
    clock: ClockWords,
): SpokenHour =
    Option
        .fromNullable(clock.hours[wordAt(tokens, index + 1)])
        .filter { hour == TWENTY && it <= MAX_UNIT }
        .fold({ SpokenHour(hour, 1) }, { unit -> SpokenHour(TWENTY + unit, 2) })

private fun minutesAt(
    tokens: List<String>,
    index: Int,
    clock: ClockWords,
): Int =
    clock.minutes.getOrDefault(wordAt(tokens, index), 0).let { tens ->
        tens + if (tens >= TWENTY && wordAt(tokens, index + 1) == "pięć") FIVE else 0
    }

private fun halfHourBefore(hour: Int): Int = if (hour == 1) NOON else hour - 1

private fun format(
    hour: Int,
    minute: Int,
): String = twoDigits(hour % HOURS_PER_DAY) + ":" + twoDigits(minute)
