package io.github.tomiwu.callfilter.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DialerReadinessTest {
    @Test
    fun `when this app holds the default dialer role then readiness is Ready`() {
        assertEquals(DialerReadiness.Ready, dialerReadiness(isDefaultDialer = true))
    }

    @Test
    fun `when another app is the default dialer then readiness is NotDefaultDialer`() {
        assertEquals(DialerReadiness.NotDefaultDialer, dialerReadiness(isDefaultDialer = false))
    }
}
