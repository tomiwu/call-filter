package io.github.tomiwu.callfilter.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ClipRulesTest {
    @Test
    fun `the three slots have the keys of the issue`() {
        assertEquals(listOf("connecting", "ask_again", "cannot_talk"), ClipSlot.entries.map { it.key })
    }

    @Test
    fun `every slot has its own file name`() {
        val names = ClipSlot.entries.map { it.fileName }

        assertEquals(listOf("connecting.wav", "ask_again.wav", "cannot_talk.wav"), names)
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun `a present clip is played`() {
        ClipSlot.entries.forEach { slot -> assertEquals(ClipAction.Play, clipAction(slot, present = true)) }
    }

    @Test
    fun `a missing connecting clip mutes and rings with no message`() {
        assertEquals(ClipAction.MuteAndRing, clipAction(ClipSlot.Connecting, present = false))
    }

    @Test
    fun `a missing ask again clip gives no second question and passes as unclear`() {
        assertEquals(ClipAction.PassUnclear, clipAction(ClipSlot.AskAgain, present = false))
    }

    @Test
    fun `a missing cannot talk clip hangs up with no message`() {
        assertEquals(ClipAction.HangUpSilently, clipAction(ClipSlot.CannotTalk, present = false))
    }

    @Test
    fun `the missing action of a slot is the action that clipAction gives`() {
        ClipSlot.entries.forEach { slot -> assertEquals(slot.whenMissing, clipAction(slot, present = false)) }
    }

    @Test
    fun `the status shows the name and the length of a stored clip`() {
        assertEquals("one.wav (2.0 s)", clipSummary(ClipSlot.Connecting, "one.wav", 2_000))
    }

    @Test
    fun `a blank stored name falls back to the file name of the slot`() {
        assertEquals("ask_again.wav (1.5 s)", clipSummary(ClipSlot.AskAgain, " ", 1_500))
        assertEquals("cannot_talk.wav", clipSummary(ClipSlot.CannotTalk, "", 0))
    }
}
