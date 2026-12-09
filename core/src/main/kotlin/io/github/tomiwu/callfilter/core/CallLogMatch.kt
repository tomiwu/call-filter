package io.github.tomiwu.callfilter.core

import arrow.core.Option
import kotlin.math.abs

/** A system call-log row, or the key of a stored note: the number as text and the start time in milliseconds. */
data class CallLogKey(
    val number: String,
    val startedAtMs: Long,
)

/** A note with the call it belongs to. */
data class StoredNote(
    val key: CallLogKey,
    val note: ScreeningNote,
)

/** The most that the start of a call-log row and the start of its note may differ. */
const val NOTE_MATCH_WINDOW_MS: Long = 10_000

private const val MIN_DIGITS = 3
private const val MIN_SUFFIX_DIGITS = 7

/** The digits of a number. A plus sign, spaces and dashes drop out. */
fun normalizedNumber(raw: String): String = raw.filter(Char::isDigit)

/**
 * True when both numbers have the same digits, or when the shorter one (at least 7 digits) ends the longer one.
 * The second case matches a national number with its international form. A hidden number never matches.
 */
fun sameNumber(
    a: String,
    b: String,
): Boolean = longerFirst(normalizedNumber(a), normalizedNumber(b)).let { (long, short) -> endsWithEnough(long, short) }

private fun longerFirst(
    a: String,
    b: String,
): Pair<String, String> = if (a.length >= b.length) a to b else b to a

private fun endsWithEnough(
    long: String,
    short: String,
): Boolean = long.endsWith(short) && enoughDigits(long, short)

private fun enoughDigits(
    long: String,
    short: String,
): Boolean = short.length >= MIN_SUFFIX_DIGITS || sameLength(long, short)

private fun sameLength(
    long: String,
    short: String,
): Boolean = short.length == long.length && short.length >= MIN_DIGITS

/**
 * Finds the note of a system call-log row: the same number and a start time within 10 s.
 * When two notes fit, the one with the nearest start wins.
 */
fun matchNote(
    entry: CallLogKey,
    notes: List<StoredNote>,
): Option<ScreeningNote> =
    Option.fromNullable(
        notes
            .filter { stored -> fits(entry, stored.key) }
            .minByOrNull { stored -> abs(stored.key.startedAtMs - entry.startedAtMs) }
            ?.note,
    )

private fun fits(
    entry: CallLogKey,
    other: CallLogKey,
): Boolean =
    abs(other.startedAtMs - entry.startedAtMs) <= NOTE_MATCH_WINDOW_MS && sameNumber(entry.number, other.number)
