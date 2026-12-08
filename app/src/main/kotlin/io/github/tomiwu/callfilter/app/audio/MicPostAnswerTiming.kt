package io.github.tomiwu.callfilter.app.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.EarlySpeechCues
import io.github.tomiwu.callfilter.core.ObviousAutoDialerPort
import io.github.tomiwu.callfilter.core.PostAnswerTimingEvent
import io.github.tomiwu.callfilter.core.PostAnswerTimingPort
import kotlin.math.sqrt

/**
 * Edge: reports silence chunks and the first remote speech after the app answers.
 *
 * Privacy (ADR 0003): the PCM chunk lives only in one reused in-memory array. This class never writes
 * audio to a file and hands out timing events only. The microphone is the call's [SharedMicrophone].
 * This class only borrows it. It opens on the first read. The caller must call [close] when the screening ends.
 * The owner of the call closes the [SharedMicrophone].
 */
class MicPostAnswerTiming(
    private val context: Context,
    private val microphone: SharedMicrophone,
    private val autoDialer: ObviousAutoDialerPort,
) : PostAnswerTimingPort,
    AutoCloseable {
    private var record: PcmSource? = null
    private var openedAtMs = 0L
    private val chunk = ShortArray(CHUNK_SAMPLES)
    private val stats = CaptureStats("mic-timing")

    override fun nextEvent(): Either<CallFilterError, PostAnswerTimingEvent> =
        either {
            val active = record ?: open().bind()
            val count =
                timingCatching("read") {
                    readWithRetry(READ_ATTEMPTS, READ_PAUSE_MS, Thread::sleep) { active.read(chunk) }
                }.bind()
            ensure(count > 0) { CallFilterError.MicrophoneUnavailable("audio read returned $count") }
            stats.add(chunk, count)
            timingEventFor(count)
        }

    override fun close() {
        record?.let { active ->
            active.close()
            logStep("mic-timing", "closed, ${stats.summary()}")
        }
        record = null
    }

    private fun open(): Either<CallFilterError, PcmSource> =
        either {
            ensure(hasMicrophonePermission()) {
                CallFilterError.Unexpected("microphone", "permission missing")
            }
            val opened = timingCatching("open") { openPcmSource(context, "before", microphone::lease) }.bind()
            record = opened
            openedAtMs = SystemClock.elapsedRealtime()
            logStep("mic-timing", "microphone open for the silence window")
            opened
        }

    private fun hasMicrophonePermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun timingEventFor(count: Int): PostAnswerTimingEvent =
        subframeLevels(count).let { levels ->
            if (levels.max() < SPEECH_LEVEL) {
                PostAnswerTimingEvent.Silence(CHUNK_MS)
            } else {
                PostAnswerTimingEvent.RemoteSpeech(
                    autoDialer.classify(EarlySpeechCues(variance(levels), SystemClock.elapsedRealtime() - openedAtMs)),
                )
            }
        }

    private fun subframeLevels(count: Int): List<Double> =
        (0 until count step SUBFRAME_SAMPLES).map { from ->
            val to = minOf(from + SUBFRAME_SAMPLES, count)
            sqrt((from until to).sumOf { index -> chunk[index].toDouble() * chunk[index] } / (to - from))
        }

    private fun variance(levels: List<Double>): Double =
        levels.average().let { mean -> levels.sumOf { level -> (level - mean) * (level - mean) } / levels.size }

    private companion object {
        const val CHUNK_SAMPLES = 1_600
        const val CHUNK_MS = 100L
        const val SUBFRAME_SAMPLES = 160
        const val READ_ATTEMPTS = 5
        const val READ_PAUSE_MS = 200L

        /** RMS level of one 10 ms subframe above which the chunk counts as speech. */
        const val SPEECH_LEVEL = 800.0
    }
}

private fun <A> timingCatching(
    stage: String,
    block: () -> A,
): Either<CallFilterError, A> =
    Either.catch(block).mapLeft { cause -> CallFilterError.Unexpected("microphone $stage", cause.javaClass.simpleName) }
