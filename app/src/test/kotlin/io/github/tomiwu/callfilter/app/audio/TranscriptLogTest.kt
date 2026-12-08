package io.github.tomiwu.callfilter.app.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TranscriptLogTest {
    @Test
    fun `a debug build gives a transcript line`() {
        assertEquals("transcript: test text", transcriptLogLine(true, "test text"))
    }

    @Test
    fun `a release build never gives a transcript line`() {
        assertNull(transcriptLogLine(false, "test text"))
    }

    @Test
    fun `an empty text gives no line`() {
        assertNull(transcriptLogLine(true, "  "))
    }
}
