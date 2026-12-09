package io.github.tomiwu.callfilter.app.audio

import android.Manifest
import io.github.tomiwu.callfilter.app.FakeContext
import io.github.tomiwu.callfilter.core.CallFilterError
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MicrophoneReadyCheckTest {
    private class Device : MicDevice {
        override fun read(into: ShortArray): Int = 0

        override fun close() = Unit
    }

    @Test
    fun `without the permission the check fails and no device opens`() {
        var opened = 0
        val ready = MicrophoneReady(FakeContext(), SharedMicrophone({ Device().also { opened += 1 } }))

        assertEquals(CallFilterError.MicrophoneUnavailable("permission missing"), ready.check().leftOrNull())
        assertEquals(0, opened)
    }

    @Test
    fun `with the permission the device opens before the answer`() {
        val microphone = SharedMicrophone({ Device() })
        val ready = MicrophoneReady(FakeContext(setOf(Manifest.permission.RECORD_AUDIO)), microphone)

        assertEquals(true, ready.check().isRight())
        microphone.close()
    }
}
