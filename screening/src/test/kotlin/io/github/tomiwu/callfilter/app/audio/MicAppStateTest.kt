package io.github.tomiwu.callfilter.app.audio

import io.github.tomiwu.callfilter.app.FakeContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MicAppStateTest {
    @Test
    fun `a missing service gives no flag`() {
        assertEquals(null, readState<String>(null) { true })
    }

    @Test
    fun `a service gives its flag`() {
        assertEquals(true, readState("service") { it.isNotEmpty() })
    }

    @Test
    fun `the state text names every flag, also when the platform has no service`() {
        assertEquals(true, captureStateText(FakeContext()).contains("a11y="))
    }
}
