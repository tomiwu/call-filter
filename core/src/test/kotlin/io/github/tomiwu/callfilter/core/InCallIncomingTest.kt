package io.github.tomiwu.callfilter.core

import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InCallIncomingTest {
    private val inventedContact = PhoneNumber("+48111000001")
    private val inventedUnknown = PhoneNumber("+48111000003")

    @Test
    fun `contact incoming rings and never auto-answers`() {
        val control = RecordingCallControl()
        val contacts = InMemoryContactsPort(setOf(inventedContact))

        val result = incomingCallStart(inventedContact, contacts, DEFAULT_REQUIRED_SILENCE_MS, control)

        assertEquals(CallPolicyState.ContactRing.right(), result)
        assertFalse(control.answered)
    }

    @Test
    fun `performCallAction answers only for Answer`() {
        val control = RecordingCallControl()
        performCallAction(CallAction.Ring, control)
        assertFalse(control.answered)
        performCallAction(CallAction.Answer, control)
        assertTrue(control.answered)
        assertFalse(control.hungUp)
    }

    @Test
    fun `performCallAction hangs up only for Drop`() {
        val control = RecordingCallControl()
        performCallAction(CallAction.Pass(PassReason.Courier), control)
        performCallAction(CallAction.PlayGreeting, control)
        assertFalse(control.hungUp)
        performCallAction(CallAction.Drop(SalesCategory.Sales), control)
        assertTrue(control.hungUp)
        assertFalse(control.answered)
    }

    @Test
    fun `unknown incoming answers when policy start requests it`() {
        val control = RecordingCallControl()
        val contacts = InMemoryContactsPort(emptySet())

        val result = incomingCallStart(inventedUnknown, contacts, DEFAULT_REQUIRED_SILENCE_MS, control)

        assertEquals(
            CallPolicyState.UnknownSilence(DEFAULT_REQUIRED_SILENCE_MS, timingEvents = emptyList()).right(),
            result,
        )
        assertTrue(control.answered)
    }

    private class RecordingCallControl : CallControlPort {
        var answered: Boolean = false
        var hungUp: Boolean = false

        override fun answerAudioOnly() {
            answered = true
        }

        override fun routeToSpeaker() = Unit

        override fun hangUp() {
            hungUp = true
        }

        override fun abortScreening() {
            hungUp = true
        }

        override fun handOverToOwner() = Unit

        override fun muteUplink() = Unit

        override fun unmuteUplink() = Unit

        override fun releaseToOwner() = Unit

        override fun callLive() = true

        override fun callConnected() = true

        override fun noteRoute(stage: String) = Unit
    }
}
