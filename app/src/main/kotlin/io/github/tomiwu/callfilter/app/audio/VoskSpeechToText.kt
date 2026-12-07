package io.github.tomiwu.callfilter.app.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.os.SystemClock
import arrow.core.Either
import arrow.core.flatMap
import arrow.core.left
import arrow.core.raise.either
import arrow.core.raise.ensure
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.OfflineClassifierEvent
import io.github.tomiwu.callfilter.core.SpeechToTextPort
import io.github.tomiwu.callfilter.core.VoskField
import io.github.tomiwu.callfilter.core.sttEvent
import io.github.tomiwu.callfilter.core.voskText
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService

/**
 * Edge: live offline Polish STT from the microphone with Vosk.
 *
 * Privacy (ADR 0003): the PCM chunk lives only in one reused in-memory array. This class never writes
 * audio to a file, never uses a recorder class, and hands out text only. The model files are not call data.
 */
class VoskSpeechToText(
    private val context: Context,
    private val modelAsset: String = VOSK_MODEL_ASSET,
) : SpeechToTextPort {
    private var session: Session? = null

    override fun start(): Either<CallFilterError, Unit> =
        either {
            closeSession()
            session = openSession().bind()
        }

    override fun nextEvent(): Either<CallFilterError, OfflineClassifierEvent> =
        session
            ?.let(::listenOnce)
            ?: CallFilterError.SpeechToTextFailed("read", "listener not started").left()

    override fun stop(): Either<CallFilterError, Unit> = sttCatching("stop") { closeSession() }

    private fun openSession(): Either<CallFilterError, Session> =
        either {
            ensure(hasMicrophonePermission()) {
                CallFilterError.SpeechToTextFailed("start", "microphone permission missing")
            }
            val model =
                sttCatching(
                    "model",
                ) { Model(StorageService.sync(context, modelAsset, MODEL_TARGET_DIR)) }.bind()
            val recognizer =
                sttCatching("recognizer") { Recognizer(model, SAMPLE_RATE_HZ.toFloat()) }
                    .onLeft { model.close() }
                    .bind()
            val record =
                sttCatching("microphone") { startedRecord() }
                    .onLeft {
                        recognizer.close()
                        model.close()
                    }.bind()
            logStep("stt", "model loaded and microphone open")
            Session(model, recognizer, record, SystemClock.elapsedRealtime())
        }

    private fun hasMicrophonePermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission", "WrongConstant")
    private fun startedRecord(): AudioRecord =
        AudioFormat
            .Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE_HZ)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
            .let { format ->
                val minBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE_HZ, format.channelMask, format.encoding)
                AudioRecord
                    .Builder()
                    .setAudioSource(AUDIO_SOURCE_VOICE_RECOGNITION)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(maxOf(minBytes, CHUNK_SAMPLES * BYTES_PER_SAMPLE * BUFFER_CHUNKS))
                    .build()
            }.also { record -> record.startRecording() }

    private fun listenOnce(active: Session): Either<CallFilterError, OfflineClassifierEvent> =
        sttCatching("read") { active.record.read(active.chunk, 0, active.chunk.size) }
            .flatMap { count ->
                if (count > 0) {
                    active.stats.add(active.chunk, count)
                    recognize(active, count)
                } else {
                    readFailed(count)
                }
            }

    private fun recognize(
        active: Session,
        count: Int,
    ): Either<CallFilterError, OfflineClassifierEvent> =
        sttCatching("recognize") {
            if (active.recognizer.acceptWaveForm(active.chunk, count)) {
                voskText(active.recognizer.result, VoskField.Final).map(active::finish)
            } else {
                voskText(active.recognizer.partialResult, VoskField.Partial).map(active::heardWith)
            }
        }.flatMap { heard -> heard.map { text -> sttEvent(text, active.listenedMs()) } }

    private fun readFailed(count: Int): Either<CallFilterError, OfflineClassifierEvent> =
        CallFilterError.SpeechToTextFailed("read", "audio read returned $count").left()

    private fun closeSession() {
        session?.close()
        session = null
    }

    /** Open recognizer state for one call. [finished] is the text of the utterances that already ended. */
    private class Session(
        val model: Model,
        val recognizer: Recognizer,
        val record: AudioRecord,
        val startedAtMs: Long,
    ) {
        val chunk = ShortArray(CHUNK_SAMPLES)
        val stats = CaptureStats("stt")
        private var finished = ""

        /** Adds an ended utterance and returns all text heard so far. */
        fun finish(text: String): String = joinHeard(finished, text).also { all -> finished = all }

        fun heardWith(running: String): String = joinHeard(finished, running)

        fun listenedMs(): Long = SystemClock.elapsedRealtime() - startedAtMs

        fun close() {
            logStep("stt", "closed after ${listenedMs()} ms, ${stats.summary()}")
            record.stop()
            record.release()
            recognizer.close()
            model.close()
        }
    }

    private companion object {
        const val VOSK_MODEL_ASSET = "vosk-model-small-pl-0.22"
        const val MODEL_TARGET_DIR = "vosk-model"
        const val SAMPLE_RATE_HZ = 16_000
        const val CHUNK_SAMPLES = 1_600
        const val BYTES_PER_SAMPLE = 2
        const val BUFFER_CHUNKS = 4

        // Value of the VOICE_RECOGNITION audio source. The class that declares it is on the detekt deny list.
        const val AUDIO_SOURCE_VOICE_RECOGNITION = 6

        fun joinHeard(
            first: String,
            second: String,
        ): String = listOf(first, second).filter { part -> part.isNotBlank() }.joinToString(" ")
    }
}

/**
 * Runs [block] and reports any failure as a value. Class name only.
 * Arrow does not catch LinkageError, for example UnsatisfiedLinkError from a missing native library.
 */
private fun <A> sttCatching(
    stage: String,
    block: () -> A,
): Either<CallFilterError, A> =
    (
        try {
            Either.catch(block)
        } catch (cause: LinkageError) {
            cause.left()
        }
    ).mapLeft { cause -> CallFilterError.SpeechToTextFailed(stage, cause.javaClass.simpleName) }
