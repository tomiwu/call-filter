package io.github.tomiwu.callfilter.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HalfFloatTest {
    @Test
    fun `normal values decode exactly`() {
        assertEquals(1.0, halfToDouble(0x3C00))
        assertEquals(2.0, halfToDouble(0x4000))
        assertEquals(-2.0, halfToDouble(0xC000))
        assertEquals(7.734375, halfToDouble(0x47BC))
        assertEquals(65504.0, halfToDouble(0x7BFF))
    }

    @Test
    fun `zero and subnormal values decode`() {
        assertEquals(0.0, halfToDouble(0x0000))
        assertEquals(Math.scalb(1.0, -24), halfToDouble(0x0001))
        assertEquals(Math.scalb(1023.0, -24), halfToDouble(0x03FF))
    }

    @Test
    fun `infinity and not-a-number decode`() {
        assertEquals(Double.POSITIVE_INFINITY, halfToDouble(0x7C00))
        assertEquals(Double.NEGATIVE_INFINITY, halfToDouble(0xFC00))
        assertTrue(halfToDouble(0x7E00).isNaN())
    }
}
