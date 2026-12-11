package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.Option
import arrow.core.flatMap
import arrow.core.left
import arrow.core.raise.either
import arrow.core.right
import arrow.core.toOption

/** One table row: the words to look for and the text that the row gives. A word that ends with `*` is a prefix. */
data class PhraseEntry(
    val words: List<String>,
    val value: String,
)

/** The words that come before a name ([lead]) and after a name ([trail]). */
data class NameCues(
    val lead: List<List<String>>,
    val trail: List<List<String>>,
)

/**
 * The fixed tables for the note slots (ADR 0008). They come from the resource files in `slots/`.
 * [companies] and [reasons] are tried from the first row down. A company comes from a courier, bank, telco,
 * or generic place. A reason comes from the cue words.
 */
data class SlotTables(
    val companies: List<PhraseEntry>,
    val firstNames: Set<String>,
    val nameCues: NameCues,
    val reasons: List<PhraseEntry>,
    val clock: ClockWords,
)

/** The text of each table file. */
data class SlotTableTexts(
    val companies: String,
    val firstNames: String,
    val nameCues: String,
    val reasons: String,
    val hours: String,
    val minutes: String,
)

private const val LEAD = "lead"
private const val TRAIL = "trail"
private val ROW_FORMAT = Regex("[^\t]*\\S[^\t]*\t[^\t]*\\S[^\t]*")
private val CUE_KINDS = setOf(LEAD, TRAIL)

/** Reads the table texts. A row that is not valid gives [CallFilterError.InvalidSlotTable]. */
fun parseSlotTables(texts: SlotTableTexts): Either<CallFilterError, SlotTables> =
    either {
        SlotTables(
            companies = phraseTable("companies", texts.companies).bind(),
            firstNames = dataLines(texts.firstNames).map(::normalizeSttText).toSet(),
            nameCues = cueTable(texts.nameCues).bind(),
            reasons = phraseTable("reasons", texts.reasons).bind(),
            clock = ClockWords(numberTable("hours", texts.hours).bind(), numberTable("minutes", texts.minutes).bind()),
        )
    }

private fun dataLines(text: String): List<String> =
    text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

private fun phraseTable(
    table: String,
    text: String,
): Either<CallFilterError, List<PhraseEntry>> =
    either {
        dataLines(text).map { line ->
            phraseEntry(table, line).bind()
        }
    }

private fun phraseEntry(
    table: String,
    line: String,
): Either<CallFilterError, PhraseEntry> =
    line.split('\t').let { cells ->
        if (ROW_FORMAT.matches(line)) {
            PhraseEntry(sttTokens(cells[0]), cells[1].trim()).right()
        } else {
            CallFilterError.InvalidSlotTable("$table has a row that is not valid").left()
        }
    }

private fun numberTable(
    table: String,
    text: String,
): Either<CallFilterError, Map<String, Int>> =
    either {
        phraseTable(table, text).bind().associate { entry ->
            entry.words.joinToString(" ") to numberOf(table, entry).bind()
        }
    }

private fun numberOf(
    table: String,
    entry: PhraseEntry,
): Either<CallFilterError, Int> =
    entry.value.toIntOrNull().toOption().toEither {
        CallFilterError.InvalidSlotTable("$table has a number that is not valid")
    }

private fun cueTable(text: String): Either<CallFilterError, NameCues> =
    phraseTable("name cues", text).flatMap { rows ->
        if (rows.all { it.value in CUE_KINDS }) {
            NameCues(
                lead = rows.filter { it.value == LEAD }.map { it.words },
                trail = rows.filter { it.value == TRAIL }.map { it.words },
            ).right()
        } else {
            CallFilterError.InvalidSlotTable("name cues need lead or trail").left()
        }
    }

/** Reads one resource file of the folder `slots/`. A missing file gives [CallFilterError.InvalidSlotTable]. */
internal fun readSlotResource(name: String): Either<CallFilterError, String> =
    catching("read slot table") { Option.fromNullable(SlotTables::class.java.getResourceAsStream("/slots/$name")) }
        .flatMap { stream -> stream.toEither { CallFilterError.InvalidSlotTable("$name is missing") } }
        .flatMap { input -> catching("read slot table") { input.use { it.readBytes().toString(Charsets.UTF_8) } } }

/** The tables of the app, read once from the resource files. */
val bundledSlotTables: Either<CallFilterError, SlotTables> by lazy { loadBundledSlotTables() }

private fun loadBundledSlotTables(): Either<CallFilterError, SlotTables> =
    either {
        parseSlotTables(
            SlotTableTexts(
                companies = readSlotResource("companies.tsv").bind(),
                firstNames = readSlotResource("first_names.txt").bind(),
                nameCues = readSlotResource("name_cues.tsv").bind(),
                reasons = readSlotResource("reasons.tsv").bind(),
                hours = readSlotResource("hours.tsv").bind(),
                minutes = readSlotResource("minutes.tsv").bind(),
            ),
        ).bind()
    }
