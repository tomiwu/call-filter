package io.github.tomiwu.callfilter.app.audio

import arrow.core.right
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.PARTIAL_INTERVAL_MS
import io.github.tomiwu.callfilter.core.SpeechEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SttSessionTest {
    private class FakeRecognizer(
        private val ends: Boolean,
    ) : SpeechRecognizer {
        var closes = 0
        var resets = 0

        override fun accept(
            chunk: ShortArray,
            count: Int,
        ): Boolean = ends

        override fun result(): String = """{ "text" : "dzień dobry" }"""

        override fun partialResult(): String = """{ "partial" : "dzień" }"""

        override fun reset() {
            resets += 1
        }

        override fun close() {
            closes += 1
        }
    }

    private class FakeSource(
        private val count: Int,
    ) : PcmSource {
        var closes = 0

        override fun read(into: ShortArray): Int = if (count < 0) error("boom") else count

        override fun close() {
            closes += 1
        }
    }

    private class Closed : AutoCloseable {
        var closes = 0

        override fun close() {
            closes += 1
        }
    }

    private fun session(
        recognizer: SpeechRecognizer,
        source: PcmSource,
        model: AutoCloseable = Closed(),
        debug: Boolean = false,
    ) = SttSession(recognizer, source, model, 100, debug) { 150 }

    @Test
    fun `an ended utterance gives a final result with its text`() {
        assertEquals(
            SpeechEvent.Final("dzień dobry"),
            session(FakeRecognizer(ends = true), FakeSource(10)).listenOnce().getOrNull(),
        )
    }

    @Test
    fun `a running utterance gives a partial result with the text so far`() {
        assertEquals(
            SpeechEvent.Partial("dzień"),
            session(FakeRecognizer(ends = false), FakeSource(10)).listenOnce().getOrNull(),
        )
    }

    @Test
    fun `the final result holds the text of the ended utterances before it`() {
        val recognizer = FakeRecognizer(ends = true)
        val session = session(recognizer, FakeSource(10))

        session.listenOnce()

        assertEquals(SpeechEvent.Final("dzień dobry dzień dobry"), session.listenOnce().getOrNull())
    }

    @Test
    fun `discard drops the text and resets the recognizer`() {
        val recognizer = FakeRecognizer(ends = true)
        val session = session(recognizer, FakeSource(10))
        session.listenOnce()

        assertEquals(Unit.right(), session.discardHeard())

        assertEquals(1, recognizer.resets)
        assertEquals(SpeechEvent.Final("dzień dobry"), session.listenOnce().getOrNull())
    }

    @Test
    fun `a recognizer that fails to reset is a speech error`() {
        val broken =
            object : SpeechRecognizer {
                override fun accept(
                    chunk: ShortArray,
                    count: Int,
                ) = true

                override fun result() = "{}"

                override fun partialResult() = "{}"

                override fun reset() = error("closed")

                override fun close() = Unit
            }

        assertEquals(
            CallFilterError.SpeechToTextFailed("discard", "IllegalStateException"),
            session(broken, FakeSource(10)).discardHeard().leftOrNull(),
        )
    }

    @Test
    fun `one chunk is one partial interval of audio`() {
        assertEquals(3_200, PARTIAL_INTERVAL_MS * 16)
    }

    @Test
    fun `a read of zero is a microphone error`() {
        assertEquals(
            CallFilterError.MicrophoneUnavailable("audio read returned 0"),
            session(FakeRecognizer(true), FakeSource(0)).listenOnce().leftOrNull(),
        )
    }

    @Test
    fun `a read that throws is a speech error`() {
        assertEquals(
            CallFilterError.SpeechToTextFailed("read", "IllegalStateException"),
            session(FakeRecognizer(true), FakeSource(-1)).listenOnce().leftOrNull(),
        )
    }

    @Test
    fun `an answer without the text field is an error value`() {
        val broken =
            object : SpeechRecognizer {
                override fun accept(
                    chunk: ShortArray,
                    count: Int,
                ) = true

                override fun result() = "{}"

                override fun partialResult() = "{}"

                override fun reset() = Unit

                override fun close() = Unit
            }

        assertEquals(true, session(broken, FakeSource(10)).listenOnce().isLeft())
    }

    @Test
    fun `close closes the source, the recognizer and the model`() {
        val recognizer = FakeRecognizer(true)
        val source = FakeSource(10)
        val model = Closed()
        val session = session(recognizer, source, model, debug = true)
        session.listenOnce()

        session.close()

        assertEquals(listOf(1, 1, 1), listOf(source.closes, recognizer.closes, model.closes))
    }

    @Test
    fun `the transcript joins ended and running text`() {
        val transcript = Transcript()

        assertEquals("a", transcript.finish("a"))
        assertEquals("a b", transcript.heardWith("b"))
        assertEquals("a b", transcript.latest())
        assertEquals("a c", transcript.finish("c"))
        transcript.reset()
        assertEquals("", transcript.latest())
        assertEquals("d", transcript.finish("d"))
        assertEquals("x", joinHeard("", "x"))
    }
}
