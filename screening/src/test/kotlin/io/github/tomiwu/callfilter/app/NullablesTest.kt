package io.github.tomiwu.callfilter.app

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class NullablesTest {
    @Test
    fun `a null takes the null branch`() {
        assertEquals("none", (null as String?).foldNullable({ "none" }) { "some $it" })
    }

    @Test
    fun `a value takes the present branch`() {
        assertEquals("some x", "x".foldNullable({ "none" }) { "some $it" })
    }

    @Test
    fun `ifPresent runs the action only for a value`() {
        val seen = mutableListOf<String>()
        (null as String?).ifPresent(seen::add)
        "x".ifPresent(seen::add)

        assertEquals(listOf("x"), seen)
    }

    @Test
    fun `permissionGranted follows the permission of the context`() {
        val context = FakeContext(granted = setOf("p.one"))

        assertEquals(true, context.permissionGranted("p.one"))
        assertEquals(false, context.permissionGranted("p.two"))
    }
}
