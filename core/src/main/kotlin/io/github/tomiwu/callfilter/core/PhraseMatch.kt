package io.github.tomiwu.callfilter.core

import arrow.core.Option
import arrow.core.firstOrNone

/*
 * Match table rows against the words of a text. A word of a row that ends with `*` matches each word that
 * starts with the same letters. Other words must be equal.
 */

private fun wordMatches(
    pattern: String,
    token: String,
): Boolean = if (pattern.endsWith('*')) token.startsWith(pattern.dropLast(1)) else token == pattern

/** True when the words of [pattern] match the tokens that start at [start]. */
internal fun phraseAt(
    tokens: List<String>,
    start: Int,
    pattern: List<String>,
): Boolean = start + pattern.size <= tokens.size && pattern.indices.all { wordMatches(pattern[it], tokens[start + it]) }

internal fun phraseStarts(
    tokens: List<String>,
    pattern: List<String>,
): List<Int> = tokens.indices.filter { phraseAt(tokens, it, pattern) }

/** The value of the first table row that has its words in the text. */
internal fun firstPhrase(
    tokens: List<String>,
    entries: List<PhraseEntry>,
): Option<String> = entries.firstOrNone { phraseStarts(tokens, it.words).isNotEmpty() }.map { it.value }
