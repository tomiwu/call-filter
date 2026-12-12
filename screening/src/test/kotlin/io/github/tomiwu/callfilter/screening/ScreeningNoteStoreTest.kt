package io.github.tomiwu.callfilter.screening

import android.database.Cursor
import arrow.core.None
import arrow.core.Some
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.CallLogKey
import io.github.tomiwu.callfilter.core.CallOutcome
import io.github.tomiwu.callfilter.core.CallerCategory
import io.github.tomiwu.callfilter.core.NO_GREETING_NOTE
import io.github.tomiwu.callfilter.core.NoteContent
import io.github.tomiwu.callfilter.core.NoteDecision
import io.github.tomiwu.callfilter.core.NoteSlots
import io.github.tomiwu.callfilter.core.ScreeningNote
import io.github.tomiwu.callfilter.core.StoredNote
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy

class ScreeningNoteStoreTest {
    private val dropped =
        StoredNote(CallLogKey("+48111000004", 10L), ScreeningNote(NoteDecision.Dropped, "finance offer"))
    private val passed = StoredNote(CallLogKey("+48111000005", 20L), ScreeningNote(NoteDecision.Pass, "courier"))
    private val withContent =
        StoredNote(
            CallLogKey("+48111000005", 20L),
            ScreeningNote(
                NoteDecision.Pass,
                "courier",
                Some(
                    NoteContent(
                        CallOutcome.Passed,
                        Some(CallerCategory.Courier),
                        Some(0.91),
                        NoteSlots(
                            Some("Marek"),
                            Some("DPD"),
                            Some("parcel on the door"),
                            Some("582124"),
                            Some("five o'clock"),
                            Some("123456789"),
                        ),
                        None,
                    ),
                ),
            ),
        )

    @Test
    fun `a saved note can be read back`() {
        val store = ScreeningNoteStore(MemoryTable())

        assertEquals(Unit, store.save(dropped).getOrNullForTest())
        store.save(passed)

        assertEquals(listOf(dropped, passed), store.all().getOrNullForTest())
    }

    @Test
    fun `a failing table gives an error value and no exception`() {
        val store = ScreeningNoteStore(BrokenTable())

        assertTrue(store.save(dropped).isLeft { it is CallFilterError.Unexpected })
        assertTrue(store.all().isLeft { it is CallFilterError.Unexpected })
    }

    @Test
    fun `the rows of a cursor become notes and the cursor is not read past its end`() {
        val rows =
            listOf(
                noteRowOf("+48111000004", 10L, "Dropped", "finance offer"),
                noteRowOf("+48111000005", 20L, "Pass", "courier"),
            )

        assertEquals(listOf(dropped, passed), rowsOf(cursorOf(rows)))
    }

    @Test
    fun `a row with a category and slots gives the content of the note`() {
        val row =
            noteRowOf(
                "+48111000005",
                20L,
                "Pass",
                "courier",
                "Passed",
                "courier",
                0.91,
                "Marek",
                "DPD",
                "parcel on the door",
                "582124",
                "five o'clock",
                "123456789",
            )

        assertEquals(listOf(withContent), rowsOf(cursorOf(listOf(row))))
    }

    @Test
    fun `a row with no slot values and an unknown category gives a content with none`() {
        val row = noteRowOf("+48111000005", 20L, "Pass", "courier", "UnclearPassed", "no_such_key", 0.4)

        assertEquals(
            listOf(
                StoredNote(
                    CallLogKey("+48111000005", 20L),
                    ScreeningNote(
                        NoteDecision.Pass,
                        "courier",
                        Some(NoteContent(CallOutcome.UnclearPassed, None, Some(0.4), NoteSlots.EMPTY, None)),
                    ),
                ),
            ),
            rowsOf(cursorOf(listOf(row))),
        )
    }

    @Test
    fun `a row with an unknown outcome has no content and keeps the fixed note`() {
        val row = noteRowOf("+48111000005", 20L, "Pass", "courier", "Gone", "courier", 0.9, "Marek")

        assertEquals(listOf(passed), rowsOf(cursorOf(listOf(row))))
    }

    @Test
    fun `the values of a note with content are written to its columns, and a note without content writes nulls`() {
        assertEquals(
            listOf(
                "Passed",
                "courier",
                "0.91",
                "Marek",
                "DPD",
                "parcel on the door",
                "582124",
                "five o'clock",
                "123456789",
            ),
            contentCells(withContent.note),
        )
        assertEquals(List(9) { null }, contentCells(passed.note))
    }

    @Test
    fun `a database of version 1 gets the new columns and a new one gets none`() {
        assertEquals(NOTE_COLUMNS.drop(4).size, upgradeStatements(1, 2).size)
        assertTrue(upgradeStatements(1, 2).all { it.startsWith("ALTER TABLE notes ADD COLUMN ") })
        assertEquals(emptyList<String>(), upgradeStatements(2, 2))
    }

    @Test
    fun `a row with an unknown decision is skipped`() {
        val rows =
            listOf(
                noteRowOf("+48111000004", 10L, "Other", "x"),
                noteRowOf("+48111000004", 10L, "NotScreened", NO_GREETING_NOTE.reasonLabel),
            )

        assertEquals(
            listOf(StoredNote(CallLogKey("+48111000004", 10L), NO_GREETING_NOTE)),
            rowsOf(cursorOf(rows)),
        )
    }

    @Test
    fun `the columns hold the number, the start, the decision, the category, the probability and the slots only`() {
        assertEquals(
            listOf(
                "number",
                "started_at",
                "decision",
                "reason",
                "outcome",
                "category",
                "confidence",
                "slot_name",
                "slot_company",
                "slot_reason",
                "slot_parcel",
                "slot_callback_time",
                "slot_callback_number",
            ),
            NOTE_COLUMNS.toList(),
        )
    }

    @Test
    fun `the note line of a note with content is the row of the call list`() {
        val notes = ScreeningNotes(listOf(withContent))

        assertEquals(
            "Passed · Courier · Marek (DPD) · parcel 582124, parcel on the door",
            notes.lineFor("+48111000005", 20L),
        )
    }

    @Test
    fun `the note lines of a loaded list match by number and start`() {
        val notes = ScreeningNotes(listOf(dropped, passed))

        assertEquals("Unknown caller: finance offer (dropped)", notes.lineFor("+48111000004", 5_000L))
        assertEquals("", notes.lineFor("+48111000004", 60_000L))
        assertEquals("", ScreeningNotes(emptyList()).lineFor("+48111000004", 10L))
        assertTrue(notes.droppedByFilter("48111000004", 10L))
        assertTrue(!notes.droppedByFilter("+48111000005", 20L))
        assertTrue(!notes.droppedByFilter("+48999999999", 20L))
    }

    @Test
    fun `the detail lines of a note with content are the detail screen of the call`() {
        val lines = ScreeningNotes(listOf(withContent)).detailFor("+48111000005", 20L)

        assertEquals("Category: Courier", lines.first().substringBefore(" ("))
        assertEquals("Outcome: Passed", lines[1])
        assertEquals("No audio or transcript is stored.", lines.last())
    }

    @Test
    fun `the detail lines of a note with no content are its fixed line, then the privacy line`() {
        assertEquals(
            listOf("Unknown caller: finance offer (dropped)", "No audio or transcript is stored."),
            ScreeningNotes(listOf(dropped)).detailFor("+48111000004", 5_000L),
        )
    }

    @Test
    fun `a call with no note has no detail lines`() {
        assertEquals(emptyList<String>(), ScreeningNotes(emptyList()).detailFor("+48111000004", 5_000L))
    }

    private fun <A> arrow.core.Either<CallFilterError, A>.getOrNullForTest(): A? = fold({ null }, { it })

    private fun arrow.core.Either<CallFilterError, *>.isLeft(check: (CallFilterError) -> Boolean): Boolean =
        fold({ error -> check(error) }, { false })
}

private class MemoryTable : NoteTable {
    private val rows = mutableListOf<StoredNote>()

    override fun insert(stored: StoredNote) {
        rows.add(stored)
    }

    override fun rows(): List<StoredNote> = rows.toList()
}

private class BrokenTable : NoteTable {
    override fun insert(stored: StoredNote): Unit = error("disk full")

    override fun rows(): List<StoredNote> = error("disk full")
}

/** A row of the notes table. The cells after the reason are the content columns. A missing cell is null. */
internal fun noteRowOf(
    number: String,
    startedAtMs: Long,
    decision: String,
    reason: String,
    vararg content: Any?,
): List<Any?> =
    listOf(number, startedAtMs, decision, reason) + content.toList() +
        List(NOTE_COLUMNS.size - 4 - content.size) { null }

/** A [Cursor] over [rows]. A cell is a String, a Long, a Double or null. It moves forward only. */
internal fun cursorOf(rows: List<List<Any?>>): Cursor {
    var position = -1

    fun cell(args: Array<Any?>): Any? = rows[position][args[0] as Int]

    val answers: Map<String, (Array<Any?>) -> Any?> =
        mapOf(
            "moveToNext" to { _ -> ++position < rows.size },
            "isNull" to { args -> cell(args) == null },
            "getString" to { args -> cell(args) as String? },
            "getInt" to { args -> (cell(args) as Number).toInt() },
            "getLong" to { args -> (cell(args) as Number).toLong() },
            "getDouble" to { args -> (cell(args) as Number).toDouble() },
        )
    return Proxy.newProxyInstance(Cursor::class.java.classLoader, arrayOf(Cursor::class.java)) { _, method, args ->
        answers[method.name]?.invoke(args ?: emptyArray())
    } as Cursor
}
