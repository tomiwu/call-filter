package io.github.tomiwu.callfilter.app.audio

import arrow.core.Either
import arrow.core.flatMap
import arrow.core.left
import io.github.tomiwu.callfilter.app.ifPresent
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.OfflineClassifierEvent
import io.github.tomiwu.callfilter.core.VoskField
import io.github.tomiwu.callfilter.core.sttEvent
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
}

internal fun joinHeard(
    first: String,
    second: String,
): String = listOf(first, second).filter { part -> part.isNotBlank() }.joinToString(" ")

/**
 * Open recognizer state for one call: it reads one chunk of PCM at a time and turns it into an event.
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

    fun listenOnce(): Either<CallFilterError, OfflineClassifierEvent> =
        sttCatching("read") { record.read(chunk) }.flatMap { count -> recognizeOrFail(count) }

    private fun recognizeOrFail(count: Int): Either<CallFilterError, OfflineClassifierEvent> =
        if (count > 0) {
            stats.add(chunk, count)
            recognize(count)
        } else {
            CallFilterError.MicrophoneUnavailable("audio read returned $count").left()
        }

    private fun recognize(count: Int): Either<CallFilterError, OfflineClassifierEvent> =
        sttCatching("recognize") { heard(recognizer.accept(chunk, count)) }
            .flatMap { heard -> heard.map { text -> sttEvent(text, listenedMs()) } }

    private fun heard(ended: Boolean): Either<CallFilterError, String> =
        if (ended) {
            voskText(recognizer.result(), VoskField.Final).map(transcript::finish)
        } else {
            voskText(recognizer.partialResult(), VoskField.Partial).map(transcript::heardWith)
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
        const val CHUNK_SAMPLES = 1_600
    }
}
