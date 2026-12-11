package io.github.tomiwu.callfilter.app.audio

import arrow.core.Either
import arrow.core.flatMap
import arrow.core.left
import io.github.tomiwu.callfilter.app.ifPresent
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.PARTIAL_INTERVAL_MS
import io.github.tomiwu.callfilter.core.SpeechEvent
import io.github.tomiwu.callfilter.core.VoskField
import io.github.tomiwu.callfilter.core.voskText

/** The speech recognizer that [SttSession] feeds with PCM. For Vosk it is a thin wrapper. */
internal interface SpeechRecognizer : AutoCloseable {
    /** Feeds [count] samples of [chunk]. True when an utterance ended. */
    fun accept(
        chunk: ShortArray,
        count: Int,
    ): Boolean

    fun result(): String

    fun partialResult(): String

    /** Drops the running utterance and the audio that it holds. */
    fun reset()
}

/** The text that the recognizer heard in one call. [finished] is the text of the utterances that already ended. */
internal class Transcript {
    private var finished = ""
    private var latest = ""

    /** Adds an ended utterance and returns all text heard so far. */
    fun finish(text: String): String =
        joinHeard(finished, text).also { all ->
            finished = all
            latest = all
        }

    fun heardWith(running: String): String = joinHeard(finished, running).also { all -> latest = all }

    fun latest(): String = latest

    /** Starts a new answer. The text of the old answer is gone. */
    fun reset() {
        finished = ""
        latest = ""
    }
}

internal fun joinHeard(
    first: String,
    second: String,
): String = listOf(first, second).filter { part -> part.isNotBlank() }.joinToString(" ")

/**
 * Open recognizer state for one call: it reads one chunk of PCM (one partial interval) at a time and turns it
 * into one event: a partial result, or a final result when the endpointer ends an utterance.
 * Privacy (ADR 0003): the chunk is one reused in-memory array. The session hands out text only.
 */
internal class SttSession(
    private val recognizer: SpeechRecognizer,
    private val record: PcmSource,
    private val model: AutoCloseable,
    private val startedAtMs: Long,
    private val debugBuild: Boolean,
    private val clockMs: () -> Long,
) {
    private val chunk = ShortArray(CHUNK_SAMPLES)
    private val stats = CaptureStats("stt")
    private val transcript = Transcript()

    fun listenOnce(): Either<CallFilterError, SpeechEvent> =
        sttCatching("read") { record.read(chunk) }.flatMap { count -> recognizeOrFail(count) }

    /** The next answer starts clean: the old text and the running utterance are gone. */
    fun discardHeard(): Either<CallFilterError, Unit> =
        sttCatching("discard") {
            transcript.reset()
            recognizer.reset()
        }

    private fun recognizeOrFail(count: Int): Either<CallFilterError, SpeechEvent> =
        if (count > 0) {
            stats.add(chunk, count)
            recognize(count)
        } else {
            CallFilterError.MicrophoneUnavailable("audio read returned $count").left()
        }

    private fun recognize(count: Int): Either<CallFilterError, SpeechEvent> =
        sttCatching("recognize") { heard(recognizer.accept(chunk, count)) }.flatMap { heard -> heard }

    private fun heard(ended: Boolean): Either<CallFilterError, SpeechEvent> =
        if (ended) {
            voskText(recognizer.result(), VoskField.Final).map(transcript::finish).map(SpeechEvent::Final)
        } else {
            voskText(recognizer.partialResult(), VoskField.Partial).map(transcript::heardWith).map(SpeechEvent::Partial)
        }

    private fun listenedMs(): Long = clockMs() - startedAtMs

    fun close() {
        transcriptLogLine(debugBuild, transcript.latest()).ifPresent { line -> logStep("stt", line) }
        logStep("stt", "closed after ${listenedMs()} ms, ${stats.summary()}")
        record.close()
        recognizer.close()
        model.close()
    }

    private companion object {
        const val SAMPLES_PER_MS = 16
        const val CHUNK_SAMPLES = PARTIAL_INTERVAL_MS * SAMPLES_PER_MS
    }
}
