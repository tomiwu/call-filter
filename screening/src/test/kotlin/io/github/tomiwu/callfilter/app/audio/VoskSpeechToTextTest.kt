package io.github.tomiwu.callfilter.app.audio

import io.github.tomiwu.callfilter.app.FakeContext
import io.github.tomiwu.callfilter.core.CallFilterError
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class VoskSpeechToTextTest {
    private val stt = VoskSpeechToText(FakeContext(), SharedMicrophone({ error("no microphone in a unit test") }))

    @Test
    fun `without a started listener the next event is an error`() {
        assertEquals(CallFilterError.SpeechToTextFailed("read", "listener not started"), stt.nextEvent().leftOrNull())
    }

    @Test
    fun `stop works without a session`() {
        assertEquals(true, stt.stop().isRight())
    }

    @Test
    fun `a model that cannot load is an error value, not an exception`() {
        assertEquals(true, stt.start().isLeft())
    }

    @Test
    fun `the recognizer wrapper is a small adapter, so the preload only starts a load`() {
        assertEquals(true, stt.preloadModel().isRight())
        stt.stop()
    }
}
