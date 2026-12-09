package io.github.tomiwu.callfilter.app.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CaptureStatsTest {
    private val warnings = mutableListOf<String>()
    private val warn: (String, String) -> Unit = { label, _ -> warnings.add(label) }

    @Test
    fun `ten all-zero reads count as silenced by the platform and warn once`() {
        val stats = CaptureStats("test", warn)
        repeat(12) { stats.add(ShortArray(4), 4) }

        assertEquals(listOf("test"), warnings)
        assertEquals(true, stats.silencedByPlatform())
        assertEquals("reads=12 zeroReads=12 peak=0", stats.summary())
    }

    @Test
    fun `one read with signal means the microphone works`() {
        val stats = CaptureStats("test", warn)
        repeat(9) { stats.add(ShortArray(4), 4) }
        stats.add(shortArrayOf(0, -300, 120, 0), 4)

        assertEquals(false, stats.silencedByPlatform())
        assertEquals("reads=10 zeroReads=9 peak=300", stats.summary())
    }

    @Test
    fun `fewer than ten reads never count as silenced`() {
        val stats = CaptureStats("test", warn)
        stats.add(ShortArray(4), 4)

        assertEquals(false, stats.silencedByPlatform())
    }

    @Test
    fun `a full-scale read warns once with its read number and the summary counts it`() {
        val messages = mutableListOf<String>()
        val stats = CaptureStats("test") { _, message -> messages.add(message) }
        repeat(3) { stats.add(ShortArray(4), 4) }
        stats.add(shortArrayOf(0, Short.MIN_VALUE, 5, 0), 4)
        stats.add(shortArrayOf(Short.MAX_VALUE, 0, 0, 0), 4)

        assertEquals(1, messages.size)
        assertEquals(true, messages.single().contains("read #4"))
        assertEquals("reads=5 zeroReads=3 peak=32768 fullScaleReads=2 firstFullScaleRead=4", stats.summary())
    }

    @Test
    fun `samples after the count are not part of the level`() {
        val stats = CaptureStats("test", warn)
        stats.add(shortArrayOf(10, Short.MIN_VALUE), 1)

        assertEquals("reads=1 zeroReads=0 peak=10", stats.summary())
        assertEquals(emptyList<String>(), warnings)
    }
}
