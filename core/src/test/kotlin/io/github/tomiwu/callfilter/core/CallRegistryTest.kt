package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Some
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CallRegistryTest {
    private fun call(
        id: Int,
        phase: CallPhase,
    ): TrackedCall = TrackedCall(id, phase, name = "", number = "+48500000001", connectedAtMs = 0)

    @Test
    fun `an empty registry has no current call`() {
        assertEquals(None, CallRegistry().current())
    }

    @Test
    fun `put adds a call and it becomes the current call`() {
        val registry = CallRegistry().put(call(1, CallPhase.Ringing))

        assertEquals(Some(call(1, CallPhase.Ringing)), registry.current())
    }

    @Test
    fun `put with a known id replaces the call and keeps one entry`() {
        val registry = CallRegistry().put(call(1, CallPhase.Ringing)).put(call(1, CallPhase.Ongoing))

        assertEquals(listOf(call(1, CallPhase.Ongoing)), registry.calls)
    }

    @Test
    fun `a ringing call is current before an older ongoing call`() {
        val registry = CallRegistry().put(call(1, CallPhase.Ongoing)).put(call(2, CallPhase.Ringing))

        assertEquals(Some(call(2, CallPhase.Ringing)), registry.current())
    }

    @Test
    fun `the oldest ongoing call is current when no call rings`() {
        val registry = CallRegistry().put(call(1, CallPhase.Ongoing)).put(call(2, CallPhase.Ongoing))

        assertEquals(Some(call(1, CallPhase.Ongoing)), registry.current())
    }

    @Test
    fun `remove drops the call with that id only`() {
        val registry = CallRegistry().put(call(1, CallPhase.Ongoing)).put(call(2, CallPhase.Ringing)).remove(2)

        assertEquals(listOf(call(1, CallPhase.Ongoing)), registry.calls)
    }

    @Test
    fun `remove of an unknown id changes nothing`() {
        val registry = CallRegistry().put(call(1, CallPhase.Ongoing))

        assertEquals(registry, registry.remove(9))
    }

    @Test
    fun `get finds a call by id`() {
        val registry = CallRegistry().put(call(1, CallPhase.Ongoing))

        assertEquals(Some(call(1, CallPhase.Ongoing)), registry.get(1))
        assertEquals(None, registry.get(2))
    }
}
