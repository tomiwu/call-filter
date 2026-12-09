package io.github.tomiwu.callfilter.app.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CaptureHelpersTest {
    @Test
    fun `the peak is the largest absolute sample of the first count samples`() {
        assertEquals(300, peakLevel(shortArrayOf(1, -300, 20, 999), 3))
        assertEquals(0, peakLevel(shortArrayOf(5), 0))
        assertEquals(0, peakLevel(shortArrayOf(5), -1))
    }

    @Test
    fun `oneIf counts a true condition`() {
        assertEquals(listOf(1, 0), listOf(oneIf(true), oneIf(false)))
    }

    @Test
    fun `bad reads count up in a row and a good read resets them`() {
        assertEquals(0, nextBadReads(7, 5))
        assertEquals(8, nextBadReads(7, 0))
        assertEquals(8, nextBadReads(7, -1))
    }

    @Test
    fun `the failure is the code of a bad read and zero after a good one`() {
        assertEquals(0, failureAfter(5))
        assertEquals(-38, failureAfter(-38))
    }

    @Test
    fun `a window counts zero reads, failed reads and the peak`() {
        val window =
            PumpWindow()
                .add(shortArrayOf(0, 0), 2)
                .add(shortArrayOf(7, -9), 2)
                .add(ShortArray(2), -1)

        assertEquals("reads=3 zeroReads=1 failedReads=1 peak=9", window.text())
    }
}
