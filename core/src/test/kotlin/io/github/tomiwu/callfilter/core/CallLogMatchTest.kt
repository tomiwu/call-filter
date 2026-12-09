package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Some
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CallLogMatchTest {
    private val dropped = ScreeningNote(NoteDecision.Dropped, "finance offer")
    private val passed = ScreeningNote(NoteDecision.Pass, "courier")
    private val notes =
        listOf(
            StoredNote(CallLogKey("+48111000004", 1_000_000L), dropped),
            StoredNote(CallLogKey("+48111000005", 1_000_000L), passed),
        )

    @Test
    fun `the same number and the same start match`() {
        assertEquals(Some(dropped), matchNote(CallLogKey("+48111000004", 1_000_000L), notes))
    }

    @Test
    fun `a start within 10 seconds matches on both sides`() {
        assertEquals(Some(dropped), matchNote(CallLogKey("+48111000004", 1_010_000L), notes))
        assertEquals(Some(dropped), matchNote(CallLogKey("+48111000004", 990_000L), notes))
    }

    @Test
    fun `a start more than 10 seconds away does not match`() {
        assertEquals(None, matchNote(CallLogKey("+48111000004", 1_010_001L), notes))
        assertEquals(None, matchNote(CallLogKey("+48111000004", 989_999L), notes))
    }

    @Test
    fun `another number does not match`() {
        assertEquals(None, matchNote(CallLogKey("+48111000006", 1_000_000L), notes))
    }

    @Test
    fun `a number with spaces or no plus matches`() {
        assertEquals(Some(dropped), matchNote(CallLogKey("48 111 000 004", 1_000_000L), notes))
        assertEquals(Some(dropped), matchNote(CallLogKey("+48-111-000-004", 1_000_000L), notes))
    }

    @Test
    fun `a national number matches the international note`() {
        assertEquals(Some(dropped), matchNote(CallLogKey("111000004", 1_000_000L), notes))
        assertEquals(Some(passed), matchNote(CallLogKey("111000005", 1_000_000L), notes))
    }

    @Test
    fun `a short number matches only when it is the same number`() {
        val short = listOf(StoredNote(CallLogKey("+4812345", 1L), dropped))
        assertEquals(Some(dropped), matchNote(CallLogKey("+4812345", 1L), short))
        assertEquals(None, matchNote(CallLogKey("12345", 1L), short))
        assertEquals(None, matchNote(CallLogKey("345", 1L), short))
    }

    @Test
    fun `a hidden number never matches`() {
        assertEquals(
            None,
            matchNote(CallLogKey("", 1_000_000L), listOf(StoredNote(CallLogKey("", 1_000_000L), dropped))),
        )
        assertEquals(
            None,
            matchNote(CallLogKey("-1", 1_000_000L), listOf(StoredNote(CallLogKey("-1", 1_000_000L), dropped))),
        )
    }

    @Test
    fun `the nearest start wins when two notes fit`() {
        val near = ScreeningNote(NoteDecision.Pass, "new number")
        val two =
            listOf(
                StoredNote(CallLogKey("+48111000004", 1_000_000L), dropped),
                StoredNote(CallLogKey("+48111000004", 1_004_000L), near),
            )
        assertEquals(Some(near), matchNote(CallLogKey("+48111000004", 1_003_000L), two))
    }

    @Test
    fun `no notes give no match`() {
        assertEquals(None, matchNote(CallLogKey("+48111000004", 1_000_000L), emptyList()))
    }
}
