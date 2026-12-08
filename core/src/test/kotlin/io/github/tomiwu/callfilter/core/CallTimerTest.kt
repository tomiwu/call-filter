package io.github.tomiwu.callfilter.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CallTimerTest {
    @Test
    fun `a call that is not connected shows zero`() {
        assertEquals("00:00", callTimerText(connectedAtMs = 0, nowMs = 90_000))
    }

    @Test
    fun `a clock that runs back shows zero`() {
        assertEquals("00:00", callTimerText(connectedAtMs = 5_000, nowMs = 1_000))
    }

    @Test
    fun `the timer shows minutes and seconds`() {
        assertEquals("01:05", callTimerText(connectedAtMs = 10_000, nowMs = 75_999))
    }

    @Test
    fun `the timer shows hours after one hour`() {
        assertEquals("1:01:01", callTimerText(connectedAtMs = 1_000, nowMs = 1_000 + 3_661_000))
    }

    @Test
    fun `the timer stays in minutes below one hour`() {
        assertEquals("59:59", callTimerText(connectedAtMs = 1_000, nowMs = 1_000 + 3_599_000))
    }
}
