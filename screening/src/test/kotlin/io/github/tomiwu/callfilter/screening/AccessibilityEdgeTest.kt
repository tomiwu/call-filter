package io.github.tomiwu.callfilter.screening

import io.github.tomiwu.callfilter.app.dialer.isServiceListed
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AccessibilityEdgeTest {
    private val wanted =
        "io.github.tomiwu.callfilter/io.github.tomiwu.callfilter.app.dialer.CallAudioAccessibilityService"

    @Test
    fun `the service is on when the setting lists it, in any letter case`() {
        assertEquals(true, isServiceListed("a.b/c.D:$wanted", wanted))
        assertEquals(true, isServiceListed(wanted.uppercase(), wanted))
    }

    @Test
    fun `the service is off when the setting lacks it or is missing`() {
        assertEquals(false, isServiceListed("a.b/c.D", wanted))
        assertEquals(false, isServiceListed(null, wanted))
    }
}
