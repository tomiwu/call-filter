package io.github.tomiwu.callfilter.screening

import arrow.core.None
import arrow.core.Some
import arrow.core.left
import arrow.core.right
import io.github.tomiwu.callfilter.core.CallDecision
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.CallLogKey
import io.github.tomiwu.callfilter.core.NO_GREETING_NOTE
import io.github.tomiwu.callfilter.core.NoteDecision
import io.github.tomiwu.callfilter.core.PassReason
import io.github.tomiwu.callfilter.core.SalesCategory
import io.github.tomiwu.callfilter.core.ScreeningNote
import io.github.tomiwu.callfilter.core.ScreeningResult
import io.github.tomiwu.callfilter.core.StoredNote
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

private fun resultOf(decision: CallDecision) = ScreeningResult(decision, decision.note).right()

class ScreeningOutcomeTest {
    @Test
    fun `a pass gives Passed with the reason label`() {
        assertEquals(
            Some(ScreeningUpdate(ScreeningState.Passed, "knows me")),
            finalUpdate(CallDecision.Pass(PassReason.KnowsMe).right()),
        )
    }

    @Test
    fun `a drop gives Dropped with the category label`() {
        assertEquals(
            Some(ScreeningUpdate(ScreeningState.Dropped, "auto-dialer")),
            finalUpdate(CallDecision.Drop(SalesCategory.AutoDialer).right()),
        )
    }

    @Test
    fun `a drop that the call control handed over gives HandedOver`() {
        assertEquals(
            Some(ScreeningUpdate(ScreeningState.HandedOver, "")),
            finalUpdate(CallDecision.Drop(SalesCategory.AutoDialer).right(), handedOver = true),
        )
    }

    @Test
    fun `a pass stays Passed when the flag is set`() {
        assertEquals(
            Some(ScreeningUpdate(ScreeningState.Passed, "courier")),
            finalUpdate(CallDecision.Pass(PassReason.Courier).right(), handedOver = true),
        )
    }

    @Test
    fun `a ring and an error give no final state`() {
        assertEquals(None, finalUpdate(CallDecision.Ring.right()))
        assertEquals(None, finalUpdate(CallFilterError.CallEnded.left()))
    }

    @Test
    fun `a microphone failure gives HandedOver`() {
        assertEquals(
            Some(ScreeningUpdate(ScreeningState.HandedOver, "")),
            finalUpdate(CallFilterError.MicrophoneUnavailable("no samples").left()),
        )
    }

    @Test
    fun `the log line of a result has the decision name or the error text`() {
        assertEquals("decision Pass", resultLine(CallDecision.Pass(PassReason.Courier).right()))
        assertEquals("stopped: call ended during the screening", resultLine(CallFilterError.CallEnded.left()))
    }

    @Test
    fun `a decision gives its note`() {
        assertEquals(
            Some(ScreeningNote(NoteDecision.Pass, "courier")),
            noteOf(resultOf(CallDecision.Pass(PassReason.Courier)), handedOver = false),
        )
        assertEquals(
            Some(ScreeningNote(NoteDecision.Dropped, "finance offer")),
            noteOf(resultOf(CallDecision.Drop(SalesCategory.Finance)), handedOver = false),
        )
    }

    @Test
    fun `a handed over call, an error and a ring give no note`() {
        assertEquals(None, noteOf(resultOf(CallDecision.Drop(SalesCategory.Finance)), handedOver = true))
        assertEquals(None, noteOf(CallFilterError.CallEnded.left(), handedOver = false))
        assertEquals(None, noteOf(resultOf(CallDecision.Ring), handedOver = false))
    }

    @Test
    fun `the save log line has the direction and the decision and no number`() {
        val stored = StoredNote(CallLogKey("+48111000004", 1L), ScreeningNote(NoteDecision.Dropped, "finance offer"))
        assertEquals("saved incoming dropped", savedLine(stored))
        assertEquals(
            "saved incoming not_screened",
            savedLine(StoredNote(CallLogKey("+48111000004", 1L), NO_GREETING_NOTE)),
        )
    }
}
