package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.getOrElse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test

internal fun bundledTables(): SlotTables =
    bundledSlotTables.getOrElse { error -> fail("bundled tables: ${error.message}") }

class SlotTablesTest {
    private val base =
        SlotTableTexts(
            companies = "dpd\tDPD",
            firstNames = "marek",
            nameCues = "tu\tlead",
            reasons = "wizyt*\tappointment",
            hours = "piętnastej\t15",
            minutes = "dziesięć\t10",
        )

    private fun parse(texts: SlotTableTexts = base): Either<CallFilterError, SlotTables> = parseSlotTables(texts)

    @Test
    fun `the bundled tables load`() {
        val tables = bundledTables()
        assertTrue(tables.companies.isNotEmpty())
        assertTrue(tables.reasons.isNotEmpty())
        assertTrue(tables.nameCues.lead.isNotEmpty())
        assertTrue(tables.nameCues.trail.isNotEmpty())
    }

    @Test
    fun `the first name table holds at least 300 different names`() {
        val names = bundledTables().firstNames
        assertTrue(names.size >= 300, "names: ${names.size}")
        val lines =
            readSlotResource("first_names.txt").getOrElse { fail(it.message) }.lines().filter {
                it.isNotBlank() &&
                    !it.startsWith("#")
            }
        assertEquals(lines.size, lines.toSet().size)
        assertTrue(names.all { name -> name == name.lowercase() && name.all { it.isLetter() } })
    }

    @Test
    fun `each phrase of the tables fits the limit of its field`() {
        val tables = bundledTables()
        assertTrue(tables.reasons.all { it.value.length <= MAX_REASON_CHARS })
        assertTrue(tables.companies.all { it.value.length <= MAX_COMPANY_CHARS })
        assertTrue(tables.reasons.all { entry -> entry.value.matches(REASON_FORMAT) })
        assertTrue(tables.companies.all { entry -> entry.value.matches(COMPANY_FORMAT) })
    }

    @Test
    fun `a missing resource is a typed error`() {
        assertEquals(
            CallFilterError.InvalidSlotTable("nothing.tsv is missing"),
            readSlotResource("nothing.tsv").swap().getOrElse { fail("expected an error") },
        )
    }

    @Test
    fun `rows are read with words and value, and comments are skipped`() {
        val tables = parse(base.copy(companies = "# comment\n\nt mobile\tT-Mobile\n")).getOrElse { fail(it.message) }
        assertEquals(listOf(PhraseEntry(listOf("t", "mobile"), "T-Mobile")), tables.companies)
    }

    @Test
    fun `cues are split in lead and trail`() {
        val tables = parse(base.copy(nameCues = "tu\tlead\nprzy telefonie\ttrail")).getOrElse { fail(it.message) }
        assertEquals(listOf(listOf("tu")), tables.nameCues.lead)
        assertEquals(listOf(listOf("przy", "telefonie")), tables.nameCues.trail)
    }

    @Test
    fun `a row without a value is a typed error`() {
        assertEquals(
            CallFilterError.InvalidSlotTable("companies has a row that is not valid"),
            parse(base.copy(companies = "dpd")).swap().getOrElse { fail("expected an error") },
        )
        assertTrue(parse(base.copy(reasons = "wizyt*\t")).isLeft())
        assertTrue(parse(base.copy(reasons = "\tappointment")).isLeft())
        assertTrue(parse(base.copy(reasons = "a\tb\tc")).isLeft())
    }

    @Test
    fun `a cue with an unknown position is a typed error`() {
        assertEquals(
            CallFilterError.InvalidSlotTable("name cues need lead or trail"),
            parse(base.copy(nameCues = "tu\tmiddle")).swap().getOrElse { fail("expected an error") },
        )
    }

    @Test
    fun `hour and minute rows are numbers`() {
        val tables = parse().getOrElse { fail(it.message) }
        assertEquals(mapOf("piętnastej" to 15), tables.clock.hours)
        assertEquals(mapOf("dziesięć" to 10), tables.clock.minutes)
    }

    @Test
    fun `an hour row that is not a number is a typed error`() {
        assertEquals(
            CallFilterError.InvalidSlotTable("hours has a number that is not valid"),
            parse(base.copy(hours = "piętnastej\tx")).swap().getOrElse { fail("expected an error") },
        )
        assertTrue(parse(base.copy(minutes = "dziesięć\t")).isLeft())
    }

    @Test
    fun `the bundled hour table has each hour from 1 to 20`() {
        assertEquals(
            (1..20).toSet(),
            bundledTables()
                .clock.hours.values
                .toSet(),
        )
    }
}
