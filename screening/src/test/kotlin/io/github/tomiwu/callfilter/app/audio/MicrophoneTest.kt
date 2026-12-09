package io.github.tomiwu.callfilter.app.audio

import android.media.AudioRecord
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class MicrophoneTest {
    @Test
    fun `a record that records stays open`() {
        var released = 0

        releaseUnlessStarted(true) { released += 1 }

        assertEquals(0, released)
    }

    @Test
    fun `a record that does not record is released and the start fails`() {
        var released = 0

        assertThrows(IllegalStateException::class.java) {
            releaseUnlessStarted(false) { released += 1 }
        }

        assertEquals(1, released)
    }

    @Test
    fun `only the recording state counts as started`() {
        assertEquals(true, isRecording(AudioRecord.RECORDSTATE_RECORDING))
        assertEquals(false, isRecording(AudioRecord.RECORDSTATE_STOPPED))
    }
}
