package io.github.tomiwu.callfilter.app.audio

import android.Manifest
import io.github.tomiwu.callfilter.app.FakeContext
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.PostAnswerTimingEvent
import io.github.tomiwu.callfilter.core.RemoteSpeechPattern
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class MicPostAnswerTimingTest {
    private class Device(
        private val level: Short,
        private val count: Int = 1_600,
    ) : MicDevice {
        override fun read(into: ShortArray): Int {
            Thread.sleep(1)
            into.fill(level)
            return count
        }

        override fun close() = Unit
    }

    private fun timing(
        dir: File,
        device: Device,
        granted: Boolean = true,
    ): Pair<MicPostAnswerTiming, SharedMicrophone> {
        val microphone = SharedMicrophone({ device })
        val context = FakeContext(if (granted) setOf(Manifest.permission.RECORD_AUDIO) else emptySet(), dir)
        return MicPostAnswerTiming(context, microphone) { RemoteSpeechPattern.ObviousAutoDialer } to microphone
    }

    @Test
    fun `quiet chunks are silence`(
        @TempDir dir: File,
    ) {
        val (timing, microphone) = timing(dir, Device(10))

        assertEquals(PostAnswerTimingEvent.Silence(100), timing.nextEvent().getOrNull())
        timing.close()
        microphone.close()
    }

    @Test
    fun `loud chunks are remote speech with the pattern of the classifier`(
        @TempDir dir: File,
    ) {
        val (timing, microphone) = timing(dir, Device(5_000, count = 1_650))

        assertEquals(
            PostAnswerTimingEvent.RemoteSpeech(RemoteSpeechPattern.ObviousAutoDialer),
            timing.nextEvent().getOrNull(),
        )
        timing.close()
        microphone.close()
    }

    @Test
    fun `a missing permission is an error`(
        @TempDir dir: File,
    ) {
        val (timing, microphone) = timing(dir, Device(10), granted = false)

        assertEquals(CallFilterError.Unexpected("microphone", "permission missing"), timing.nextEvent().leftOrNull())
        microphone.close()
    }

    @Test
    fun `a read of zero samples is a microphone error`(
        @TempDir dir: File,
    ) {
        val (timing, microphone) = timing(dir, Device(10, count = 0))

        assertEquals(true, timing.nextEvent().isLeft())
        timing.close()
        microphone.close()
    }

    @Test
    fun `a device that cannot open is an error value`(
        @TempDir dir: File,
    ) {
        val microphone = SharedMicrophone({ error("no device") })
        val context = FakeContext(setOf(Manifest.permission.RECORD_AUDIO), dir)
        val timing = MicPostAnswerTiming(context, microphone) { RemoteSpeechPattern.Other }

        assertEquals(true, timing.nextEvent().isLeft())
    }

    @Test
    fun `close without a read does nothing`(
        @TempDir dir: File,
    ) {
        val (timing, microphone) = timing(dir, Device(10))

        timing.close()

        microphone.close()
    }
}
