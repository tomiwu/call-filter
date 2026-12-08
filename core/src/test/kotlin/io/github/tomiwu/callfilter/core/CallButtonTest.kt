package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Some
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CallButtonTest {
    @Test
    fun `the ringing screen offers answer and decline`() {
        assertEquals(listOf(CallButton.Answer, CallButton.Decline), screenButtons(CallPhase.Ringing))
    }

    @Test
    fun `the ongoing screen offers hang up, mute and speaker`() {
        assertEquals(
            listOf(CallButton.HangUp, CallButton.Mute, CallButton.Speaker),
            screenButtons(CallPhase.Ongoing),
        )
    }

    @Test
    fun `the ringing notification offers answer and decline`() {
        assertEquals(listOf(CallButton.Answer, CallButton.Decline), notificationButtons(CallPhase.Ringing))
    }

    @Test
    fun `the ongoing notification offers hang up only`() {
        assertEquals(listOf(CallButton.HangUp), notificationButtons(CallPhase.Ongoing))
    }

    @Test
    fun `each button has a stable log name`() {
        assertEquals(
            listOf("answer", "decline", "hangup", "mute", "speaker"),
            CallButton.entries.map { button -> button.logName },
        )
    }

    @Test
    fun `a ringing call shows a full screen intent and an ongoing call does not`() {
        assertEquals(true, usesFullScreenIntent(CallPhase.Ringing))
        assertEquals(false, usesFullScreenIntent(CallPhase.Ongoing))
    }
}

class CallButtonParseTest {
    @Test
    fun `a log name gives back its button`() {
        CallButton.entries.forEach { button ->
            assertEquals(Some(button), callButtonOf(button.logName))
        }
    }

    @Test
    fun `an unknown log name gives none`() {
        assertEquals(None, callButtonOf("dance"))
    }
}
