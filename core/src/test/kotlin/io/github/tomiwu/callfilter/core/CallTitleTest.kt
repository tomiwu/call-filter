package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Some
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CallTitleTest {
    private fun call(
        name: String,
        number: String,
    ): TrackedCall = TrackedCall(1, CallPhase.Ringing, name, number, connectedAtMs = 0)

    @Test
    fun `the contact name is the title when it is set`() {
        assertEquals(Some("Anna Test"), call("Anna Test", "+48500000001").title())
    }

    @Test
    fun `the number is the title when the name is blank`() {
        assertEquals(Some("+48500000001"), call("  ", "+48500000001").title())
    }

    @Test
    fun `there is no title when the name and the number are blank`() {
        assertEquals(None, call("", " ").title())
    }
}
