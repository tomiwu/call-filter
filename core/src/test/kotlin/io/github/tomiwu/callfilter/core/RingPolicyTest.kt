package io.github.tomiwu.callfilter.core

import arrow.core.left
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RingPolicyTest {
    private val inventedContact = PhoneNumber("+48111000001")
    private val inventedUnknown = PhoneNumber("+48111000003")
    private val contacts = InMemoryContactsPort(setOf(inventedContact))
    private val ready = LoggingGreetingPlayer(CallLog())
    private val notReady =
        LoggingGreetingPlayer(CallLog(), checkResult = CallFilterError.InvalidGreetingAsset("no file").left())

    @Test
    fun `a contact call rings`() {
        assertEquals(RingDecision.Ring, ringDecision(inventedContact, contacts, ready))
    }

    @Test
    fun `an unknown call that the filter screens stays silent`() {
        assertEquals(RingDecision.Silent, ringDecision(inventedUnknown, contacts, ready))
    }

    @Test
    fun `an unknown call rings when no greeting can play, because the filter does not answer`() {
        assertEquals(RingDecision.Ring, ringDecision(inventedUnknown, contacts, notReady))
    }

    @Test
    fun `a contact call does not check the greeting`() {
        val log = CallLog()
        ringDecision(inventedContact, contacts, LoggingGreetingPlayer(log))
        assertEquals(emptyList<String>(), log.entries)
    }

    @Test
    fun `a silent call gives no sound and no vibration in every ringer mode`() {
        RingerMode.entries.forEach { mode ->
            assertEquals(RingOutput(sound = false, vibration = false), ringOutput(RingDecision.Silent, mode))
        }
    }

    @Test
    fun `a ringing call follows the ringer mode`() {
        assertEquals(RingOutput(sound = true, vibration = true), ringOutput(RingDecision.Ring, RingerMode.Normal))
        assertEquals(RingOutput(sound = false, vibration = true), ringOutput(RingDecision.Ring, RingerMode.Vibrate))
        assertEquals(RingOutput(sound = false, vibration = false), ringOutput(RingDecision.Ring, RingerMode.Silent))
    }
}
