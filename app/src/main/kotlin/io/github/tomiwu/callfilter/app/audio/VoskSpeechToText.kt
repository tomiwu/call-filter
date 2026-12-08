package io.github.tomiwu.callfilter.app.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import arrow.core.Either
import arrow.core.flatMap
import arrow.core.left
import arrow.core.raise.either
import arrow.core.raise.ensure
import io.github.tomiwu.callfilter.BuildConfig
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.OfflineClassifierEvent
import io.github.tomiwu.callfilter.core.SpeechToTextPort
import io.github.tomiwu.callfilter.core.VoskField
import io.github.tomiwu.callfilter.core.sttEvent
import io.github.tomiwu.callfilter.core.voskText
import org.vosk.Model
import org.vosk.Recognizer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Edge: live offline Polish STT from the microphone with Vosk.
 *
 * Privacy (ADR 0003): the PCM chunk lives only in one reused in-memory array. This class never writes
 * audio to a file, never uses a recorder class, and hands out text only. The model files are not call data.
 */
class VoskSpeechToText(
    private val context: Context,
    private val microphone: SharedMicrophone,
    private val modelAsset: String = VOSK_MODEL_ASSET,
    loadExecutor: ExecutorService = sharedLoadExecutor,
) : SpeechToTextPort {
    private val modelLoader =
        VoskModelLoader(context, modelAsset, MODEL_TARGET_DIR, loadExecutor)
    private var session: Session? = null

    override fun preloadModel(): Either<CallFilterError, Unit> =
        either {
            closeSession()
            modelLoader.begin().bind()
        }

    override fun start(): Either<CallFilterError, Unit> =
        either {
            closeSession()
            session = openSession(modelLoader.takeModel().bind()).bind()
        }

    override fun nextEvent(): Either<CallFilterError, OfflineClassifierEvent> =
        session
            ?.let(::listenOnce)
            ?: CallFilterError.SpeechToTextFailed("read", "listener not started").left()

    override fun stop(): Either<CallFilterError, Unit> =
        sttCatching("stop") {
            closeSession()
            modelLoader.discard()
        }

    private fun openSession(model: Model): Either<CallFilterError, Session> =
        either {
            ensure(hasMicrophonePermission()) {
                CallFilterError.SpeechToTextFailed("start", "microphone permission missing")
            }
            val recognizer =
                sttCatching("recognizer") { Recognizer(model, SAMPLE_RATE_HZ.toFloat()) }
                    .onLeft { model.close() }
                    .bind()
            val record =
                sttCatching("microphone") { openPcmSource(context, "after", microphone::lease) }
                    .onLeft {
                        recognizer.close()
                        model.close()
                    }.bind()
            microphone.discardBuffered()
            logStep("stt", "model loaded and microphone open")
            Session(model, recognizer, record, SystemClock.elapsedRealtime())
        }

    private fun hasMicrophonePermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun listenOnce(active: Session): Either<CallFilterError, OfflineClassifierEvent> =
        sttCatching("read") { active.record.read(active.chunk) }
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
        CallFilterError.MicrophoneUnavailable("audio read returned $count").left()

    private fun closeSession() {
        session?.close()
        session = null
    }

    /** Open recognizer state for one call. [finished] is the text of the utterances that already ended. */
    private class Session(
        val model: Model,
        val recognizer: Recognizer,
        val record: PcmSource,
        val startedAtMs: Long,
    ) {
        val chunk = ShortArray(CHUNK_SAMPLES)
        val stats = CaptureStats("stt")
        private var finished = ""
        private var latest = ""

        /** Adds an ended utterance and returns all text heard so far. */
        fun finish(text: String): String =
            joinHeard(finished, text).also { all ->
                finished = all
                latest = all
            }

        fun heardWith(running: String): String = joinHeard(finished, running).also { all -> latest = all }

        fun listenedMs(): Long = SystemClock.elapsedRealtime() - startedAtMs

        fun close() {
            transcriptLogLine(BuildConfig.DEBUG, latest)?.let { line -> logStep("stt", line) }
            logStep("stt", "closed after ${listenedMs()} ms, ${stats.summary()}")
            record.close()
            recognizer.close()
            model.close()
        }
    }

    private companion object {
        const val VOSK_MODEL_ASSET = "vosk-model-small-pl-0.22"
        const val MODEL_TARGET_DIR = "vosk-model"
        const val SAMPLE_RATE_HZ = 16_000
        const val CHUNK_SAMPLES = 1_600

        val sharedLoadExecutor: ExecutorService = Executors.newSingleThreadExecutor()

        fun joinHeard(
            first: String,
            second: String,
        ): String = listOf(first, second).filter { part -> part.isNotBlank() }.joinToString(" ")
    }
}
