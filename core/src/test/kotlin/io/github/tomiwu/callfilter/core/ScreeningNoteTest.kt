package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Some
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ScreeningNoteTest {
    @Test
    fun `a pass note names the pass reason`() {
        val note = CallDecision.Pass(PassReason.Courier).note
        assertEquals(Some(ScreeningNote(NoteDecision.Pass, "courier")), note)
        assertEquals("Unknown caller: courier (pass)", note.map(::screeningNoteText).getOrEmpty())
    }

    @Test
    fun `each pass reason has its own text`() {
        assertEquals(
            listOf(
                "Unknown caller: courier (pass)",
                "Unknown caller: knows me (pass)",
                "Unknown caller: new number (pass)",
            ),
            listOf(PassReason.Courier, PassReason.KnowsMe, PassReason.NewNumber)
                .map { reason -> noteText(CallDecision.Pass(reason)) },
        )
    }

    @Test
    fun `each drop category has its own text`() {
        assertEquals(
            listOf(
                "Unknown caller: marketing offer (dropped)",
                "Unknown caller: finance offer (dropped)",
                "Unknown caller: sales offer (dropped)",
                "Unknown caller: auto-dialer (dropped)",
                "Unknown caller: unclear after 10 s (dropped)",
            ),
            listOf(
                SalesCategory.Marketing,
                SalesCategory.Finance,
                SalesCategory.Sales,
                SalesCategory.AutoDialer,
                SalesCategory.Unclear,
            ).map { category -> noteText(CallDecision.Drop(category)) },
        )
    }

    @Test
    fun `the unclear default decision is not a sales drop`() {
        assertEquals(CallDecision.Drop(SalesCategory.Unclear), CLASSIFIER_UNCLEAR_DEFAULT)
    }

    @Test
    fun `a ring decision has no note`() {
        assertEquals(None, CallDecision.Ring.note)
    }

    @Test
    fun `the not screened note says why`() {
        assertEquals("No greeting imported: not screened", screeningNoteText(NO_GREETING_NOTE))
        assertEquals(NoteDecision.NotScreened, NO_GREETING_NOTE.decision)
    }

    @Test
    fun `a stored decision name gives the decision back`() {
        assertEquals(NoteDecision.entries.map { Some(it) }, NoteDecision.entries.map { noteDecisionOf(it.name) })
        assertEquals(None, noteDecisionOf("Other"))
    }

    private fun noteText(decision: CallDecision): String = decision.note.map(::screeningNoteText).getOrEmpty()

    private fun arrow.core.Option<String>.getOrEmpty(): String = fold({ "" }, { it })
}
