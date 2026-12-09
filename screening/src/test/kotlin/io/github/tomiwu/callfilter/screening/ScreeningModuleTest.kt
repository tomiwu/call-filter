package io.github.tomiwu.callfilter.screening

import io.github.tomiwu.callfilter.core.phoneNumber
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScreeningModuleTest {
    @Test
    fun `the module sees the core module`() {
        assertTrue(phoneNumber("+48000000000").isRight())
    }
}
