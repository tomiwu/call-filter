package io.github.tomiwu.callfilter.screening

import io.github.tomiwu.callfilter.core.CallDirection
import io.github.tomiwu.callfilter.core.CallListEntry
import io.github.tomiwu.callfilter.core.CallLogKey
import io.github.tomiwu.callfilter.core.CallLogRow
import io.github.tomiwu.callfilter.core.NoteDecision
import io.github.tomiwu.callfilter.core.ScreeningNote
import io.github.tomiwu.callfilter.core.StoredNote
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CallLogReaderTest {
    @Test
    fun `the rows of the system call log keep type, number, start and duration`() {
        val cursor =
            cursorOf(
                listOf(
                    listOf(1L, "+48111000004", 5_000L, 0L),
                    listOf(2L, "+48111000009", 1_000L, 62L),
                ),
            )

        assertEquals(
            listOf(CallLogRow(1, "+48111000004", 5_000L, 0), CallLogRow(2, "+48111000009", 1_000L, 62)),
            callLogRowsOf(cursor),
        )
    }

    @Test
    fun `a missing number is an empty text`() {
        assertEquals(CallLogRow(3, "", 7L, 0), callLogRowsOf(cursorOf(listOf(listOf(3L, "", 7L, 0L)))).single())
    }

    @Test
    fun `each entry becomes one row of the provider columns`() {
        val entry =
            CallListEntry(
                CallDirection.DroppedByFilter,
                "+48111000004",
                5_000L,
                4,
                "Unknown caller: finance offer (dropped)",
            )
        val rows = mutableListOf<List<Any>>()

        fillRows(listOf(entry)) { row -> rows.add(row.toList()) }

        assertEquals(
            listOf(listOf("dropped_by_filter", "+48111000004", 5_000L, 4, "Unknown caller: finance offer (dropped)")),
            rows,
        )
        assertEquals(listOf("direction", "number", "started_at", "duration", "note"), ENTRY_COLUMNS.toList())
    }

    @Test
    fun `no cursor, a failure and a cursor give rows or none`() {
        val cursor = cursorOf(listOf(listOf(1L, "+48111000004", 5_000L, 0L)))

        assertEquals(emptyList<CallLogRow>(), rowsFrom { null })
        assertEquals(emptyList<CallLogRow>(), rowsFrom { error("no permission") })
        assertEquals(listOf(CallLogRow(1, "+48111000004", 5_000L, 0)), rowsFrom { cursor })
    }

    @Test
    fun `the reader joins each row with its note`() {
        val notes =
            listOf(StoredNote(CallLogKey("+48111000004", 5_000L), ScreeningNote(NoteDecision.Dropped, "finance offer")))
        val reader =
            CallLogReader(
                rows = { listOf(CallLogRow(1, "+48111000004", 5_000L, 0), CallLogRow(3, "+48111000009", 6_000L, 0)) },
                notes = { notes },
            )

        assertEquals(
            listOf(
                CallListEntry(
                    CallDirection.DroppedByFilter,
                    "+48111000004",
                    5_000L,
                    0,
                    "Unknown caller: finance offer (dropped)",
                ),
                CallListEntry(CallDirection.Missed, "+48111000009", 6_000L, 0, ""),
            ),
            reader.entries(),
        )
    }
}
