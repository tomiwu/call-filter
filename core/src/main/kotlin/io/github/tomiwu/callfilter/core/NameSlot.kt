package io.github.tomiwu.callfilter.core

import arrow.core.Option
import arrow.core.firstOrNone
import java.util.Locale

/*
 * The name slot (ADR 0008). A name is stored only when it has a known first name (table `first_names.txt`)
 * and a cue: the first name comes right after a lead cue ("tu", "mówi", "to ja") or right before a trail cue
 * ("przy telefonie", "z tej strony"). The name has at most 2 words: the first name and one more word that is
 * a known first name or has the ending of a surname.
 */

private val SURNAME_ENDINGS = listOf("ski", "ska", "cki", "cka", "dzki", "dzka", "wicz", "czyk", "czak")
private const val MIN_SURNAME_CHARS = 5

internal fun extractName(
    tokens: List<String>,
    tables: SlotTables,
): Option<String> =
    leadName(tokens, tables)
        .let { lead -> if (lead.isSome()) lead else trailName(tokens, tables) }
        .map(::titleCase)

/** A known first name right after a lead cue, for example "tu marek" or "mówi jan kowalski". */
private fun leadName(
    tokens: List<String>,
    tables: SlotTables,
): Option<List<String>> =
    tables.nameCues.lead
        .flatMap { cue -> phraseStarts(tokens, cue).map { it + cue.size } }
        .map { start -> nameAt(tokens, start, tables) }
        .firstOrNone { it.isNotEmpty() }

/** A known first name right before a trail cue, for example "marek przy telefonie". */
private fun trailName(
    tokens: List<String>,
    tables: SlotTables,
): Option<List<String>> =
    tables.nameCues.trail
        .flatMap { cue -> phraseStarts(tokens, cue).map { it - 1 } }
        .flatMap { end ->
            listOf(end - 1, end).filter { it >= 0 }.map { start -> nameEndingAt(tokens, start, end, tables) }
        }.firstOrNone { it.isNotEmpty() }

private fun nameEndingAt(
    tokens: List<String>,
    start: Int,
    end: Int,
    tables: SlotTables,
): List<String> = nameAt(tokens, start, tables).let { name -> if (start + name.size - 1 == end) name else emptyList() }

/** The name that starts at [start]: a known first name and at most 1 more word. Empty when there is none. */
private fun nameAt(
    tokens: List<String>,
    start: Int,
    tables: SlotTables,
): List<String> =
    tokens
        .drop(start)
        .take(1)
        .filter { it in tables.firstNames }
        .flatMap { first -> listOf(first) + secondNameWord(tokens, start + 1, tables) }

private fun secondNameWord(
    tokens: List<String>,
    index: Int,
    tables: SlotTables,
): List<String> = tokens.drop(index).take(1).filter { it in tables.firstNames || isSurname(it) }

private fun isSurname(word: String): Boolean =
    word.length >= MIN_SURNAME_CHARS && SURNAME_ENDINGS.any { word.endsWith(it) }

private fun titleCase(words: List<String>): String =
    words.joinToString(" ") { word -> word.replaceFirstChar { it.titlecase(Locale.ROOT) } }
