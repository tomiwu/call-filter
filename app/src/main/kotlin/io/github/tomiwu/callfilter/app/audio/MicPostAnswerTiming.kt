package io.github.tomiwu.callfilter.app.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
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
 * audio to a file and hands out timing events only. The microphone opens on the first read.
 * The caller must call [close] when the screening ends.
 */
class MicPostAnswerTiming(
    private val context: Context,
    private val autoDialer: ObviousAutoDialerPort,
) : PostAnswerTimingPort,
    AutoCloseable {
    private var record: AudioRecord? = null
    private var openedAtMs = 0L
    private val chunk = ShortArray(CHUNK_SAMPLES)
    private val stats = CaptureStats("mic-timing")

    override fun nextEvent(): Either<CallFilterError, PostAnswerTimingEvent> =
        either {
            val active = record ?: open().bind()
            val count = timingCatching("read") { active.read(chunk, 0, chunk.size) }.bind()
            ensure(count > 0) { CallFilterError.Unexpected("microphone read", "audio read returned $count") }
            stats.add(chunk, count)
            timingEventFor(count)
        }

    override fun close() {
        record?.let { active ->
            active.stop()
            active.release()
            logStep("mic-timing", "closed, ${stats.summary()}")
        }
        record = null
    }

    private fun open(): Either<CallFilterError, AudioRecord> =
        either {
            ensure(hasMicrophonePermission()) {
                CallFilterError.Unexpected("microphone", "permission missing")
            }
            val opened = timingCatching("open") { startedRecord() }.bind()
            record = opened
            openedAtMs = SystemClock.elapsedRealtime()
            logStep("mic-timing", "microphone open for the silence window")
            opened
        }

    private fun hasMicrophonePermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission", "WrongConstant")
    private fun startedRecord(): AudioRecord =
        AudioRecord
            .Builder()
            .setAudioSource(AUDIO_SOURCE_VOICE_RECOGNITION)
            .setAudioFormat(
                AudioFormat
                    .Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE_HZ)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build(),
            ).setBufferSizeInBytes(CHUNK_SAMPLES * BYTES_PER_SAMPLE * BUFFER_CHUNKS)
            .build()
            .also { started -> started.startRecording() }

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
        const val SAMPLE_RATE_HZ = 16_000
        const val CHUNK_SAMPLES = 1_600
        const val CHUNK_MS = 100L
        const val SUBFRAME_SAMPLES = 160
        const val BYTES_PER_SAMPLE = 2
        const val BUFFER_CHUNKS = 4

        /** RMS level of one 10 ms subframe above which the chunk counts as speech. */
        const val SPEECH_LEVEL = 800.0

        // Value of the VOICE_RECOGNITION audio source. The class that declares it is on the detekt deny list.
        const val AUDIO_SOURCE_VOICE_RECOGNITION = 6
    }
}

private fun <A> timingCatching(
    stage: String,
    block: () -> A,
): Either<CallFilterError, A> =
    Either.catch(block).mapLeft { cause -> CallFilterError.Unexpected("microphone $stage", cause.javaClass.simpleName) }
