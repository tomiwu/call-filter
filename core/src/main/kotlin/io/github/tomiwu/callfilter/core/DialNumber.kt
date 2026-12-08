package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right

/** The keys of the dial pad, row by row. */
val DIAL_PAD_ROWS: List<List<String>> =
    listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("*", "0", "#"),
        listOf("+"),
    )

private val separators = Regex("[\\s().-]")
private val dialable = Regex("^\\+?[0-9*#]+$")

/** Each rule rewrites one kind of typed number. The result of a rule starts with "+", so no later rule matches it. */
private val countryRules: List<Pair<Regex, String>> =
    listOf(
        Regex("^00([0-9]+)$") to "+$1",
        Regex("^([0-9]{9})$") to "+48$1",
        Regex("^(48[0-9]{9})$") to "+$1",
    )

private fun withCountryCode(cleaned: String): String =
    countryRules.fold(cleaned) { text, (rule, replacement) -> rule.replace(text, replacement) }

private fun reasonOf(cleaned: String): String = if (cleaned.isEmpty()) "empty" else "characters"

/**
 * Turns a typed number into a [DialString].
 * It removes spaces, dots, dashes and brackets. A 9-digit number gets the default country code +48.
 * A leading 00 becomes +. Short numbers and service codes (with * or #) stay as typed.
 * The error holds a fixed reason, never the typed number.
 */
fun normalizeDialNumber(raw: String): Either<CallFilterError, DialString> =
    separators.replace(raw, "").let { cleaned ->
        if (dialable.matches(cleaned)) {
            DialString(withCountryCode(cleaned)).right()
        } else {
            CallFilterError.InvalidPhoneNumber(reasonOf(cleaned)).left()
        }
    }
