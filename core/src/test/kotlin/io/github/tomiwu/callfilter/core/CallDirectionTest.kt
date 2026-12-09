package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Some
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CallDirectionTest {
    private val dropped = Some(ScreeningNote(NoteDecision.Dropped, "finance offer"))
    private val passed = Some(ScreeningNote(NoteDecision.Pass, "courier"))

    @Test
    fun `a call log type with no note gives its plain direction`() {
        assertEquals(
            listOf(
                CallDirection.Incoming,
                CallDirection.Outgoing,
                CallDirection.Missed,
                CallDirection.Other,
                CallDirection.Other,
            ),
            listOf(1, 2, 3, 4, 6).map { type -> callDirection(type, None) },
        )
    }

    @Test
    fun `a dropped call shows once as dropped by the filter`() {
        assertEquals(
            listOf(CallDirection.DroppedByFilter, CallDirection.DroppedByFilter, CallDirection.DroppedByFilter),
            listOf(1, 3, 5).map { type -> callDirection(type, dropped) },
        )
    }

    @Test
    fun `a passed call keeps its direction`() {
        assertEquals(CallDirection.Incoming, callDirection(1, passed))
    }

    @Test
    fun `an outgoing call is never dropped by the filter`() {
        assertEquals(CallDirection.Outgoing, callDirection(2, dropped))
    }

    @Test
    fun `the direction has a code and a label`() {
        assertEquals("dropped_by_filter", CallDirection.DroppedByFilter.code)
        assertEquals("Dropped by filter", CallDirection.DroppedByFilter.label)
    }

    @Test
    fun `a list entry carries direction, number, start, duration and note text`() {
        val notes =
            listOf(StoredNote(CallLogKey("+48111000004", 5_000L), ScreeningNote(NoteDecision.Dropped, "finance offer")))
        assertEquals(
            CallListEntry(
                CallDirection.DroppedByFilter,
                "+48111000004",
                5_000L,
                0,
                "Unknown caller: finance offer (dropped)",
            ),
            listEntry(CallLogRow(1, "+48111000004", 5_000L, 0), notes),
        )
        assertEquals(
            CallListEntry(CallDirection.Missed, "+48111000009", 5_000L, 0, ""),
            listEntry(CallLogRow(3, "+48111000009", 5_000L, 0), notes),
        )
    }
}
