package io.github.tomiwu.callfilter.screening

import android.database.Cursor
import arrow.core.Some
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.CallLogKey
import io.github.tomiwu.callfilter.core.NO_GREETING_NOTE
import io.github.tomiwu.callfilter.core.NoteDecision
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
                listOf("+48111000004", 10L, "Dropped", "finance offer"),
                listOf("+48111000005", 20L, "Pass", "courier"),
            )

        assertEquals(listOf(dropped, passed), rowsOf(cursorOf(rows)))
    }

    @Test
    fun `a row with an unknown decision is skipped`() {
        val rows =
            listOf(
                listOf("+48111000004", 10L, "Other", "x"),
                listOf("+48111000004", 10L, "NotScreened", NO_GREETING_NOTE.reasonLabel),
            )

        assertEquals(
            listOf(StoredNote(CallLogKey("+48111000004", 10L), NO_GREETING_NOTE)),
            rowsOf(cursorOf(rows)),
        )
    }

    @Test
    fun `the columns hold the number, the start, the decision name and the label only`() {
        assertEquals(listOf("number", "started_at", "decision", "reason"), NOTE_COLUMNS.toList())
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

/** A [Cursor] over [rows]. A cell is a String or a Long. It moves forward only. */
internal fun cursorOf(rows: List<List<Any>>): Cursor {
    var position = -1
    return Proxy.newProxyInstance(Cursor::class.java.classLoader, arrayOf(Cursor::class.java)) { _, method, args ->
        when (method.name) {
            "moveToNext" -> (++position < rows.size)
            "getString" -> rows[position][args[0] as Int] as String
            "getInt" -> (rows[position][args[0] as Int] as Number).toInt()
            "getLong" -> (rows[position][args[0] as Int] as Number).toLong()
            else -> null
        }
    } as Cursor
}
