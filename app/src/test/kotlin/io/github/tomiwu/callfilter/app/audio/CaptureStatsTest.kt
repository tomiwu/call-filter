package io.github.tomiwu.callfilter.app.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CaptureStatsTest {
    @Test
    fun `ten all-zero reads count as silenced by the platform`() {
        val stats = CaptureStats("test")
        repeat(10) { stats.add(ShortArray(4), 4) }

        assertEquals(true, stats.silencedByPlatform())
        assertEquals("reads=10 zeroReads=10 peak=0", stats.summary())
    }

    @Test
    fun `one read with signal means the microphone works`() {
        val stats = CaptureStats("test")
        repeat(9) { stats.add(ShortArray(4), 4) }
        stats.add(shortArrayOf(0, -300, 120, 0), 4)

        assertEquals(false, stats.silencedByPlatform())
        assertEquals("reads=10 zeroReads=9 peak=300", stats.summary())
    }

    @Test
    fun `fewer than ten reads never count as silenced`() {
        val stats = CaptureStats("test")
        stats.add(ShortArray(4), 4)

        assertEquals(false, stats.silencedByPlatform())
    }
}
