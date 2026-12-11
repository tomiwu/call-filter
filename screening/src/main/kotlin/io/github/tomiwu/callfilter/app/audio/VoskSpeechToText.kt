package io.github.tomiwu.callfilter.app.audio

import android.Manifest
import android.content.Context
import android.os.SystemClock
import arrow.core.Either
import arrow.core.left
import arrow.core.raise.either
import arrow.core.raise.ensure
import io.github.tomiwu.callfilter.app.foldNullable
import io.github.tomiwu.callfilter.app.ifPresent
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.app.permissionGranted
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.EndpointerDelays
import io.github.tomiwu.callfilter.core.SpeechEvent
import io.github.tomiwu.callfilter.core.SpeechToTextPort
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService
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
    private val debugBuild: Boolean = false,
    modelAsset: String = VOSK_MODEL_ASSET,
    loadExecutor: ExecutorService = sharedLoadExecutor,
) : SpeechToTextPort {
    private val modelLoader =
        VoskModelLoader({ Model(StorageService.sync(context, modelAsset, MODEL_TARGET_DIR)) }, loadExecutor)
    private var session: SttSession? = null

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

    override fun nextEvent(): Either<CallFilterError, SpeechEvent> =
        session.foldNullable(
            { CallFilterError.SpeechToTextFailed("read", "listener not started").left() },
            SttSession::listenOnce,
        )

    override fun discardHeard(): Either<CallFilterError, Unit> =
        session
            .foldNullable(
                { CallFilterError.SpeechToTextFailed("discard", "listener not started").left() },
                SttSession::discardHeard,
            ).also { microphone.discardBuffered() }

    override fun stop(): Either<CallFilterError, Unit> =
        sttCatching("stop") {
            closeSession()
            modelLoader.discard()
        }

    private fun openSession(model: Model): Either<CallFilterError, SttSession> =
        either {
            ensure(context.permissionGranted(Manifest.permission.RECORD_AUDIO)) {
                CallFilterError.SpeechToTextFailed("start", "microphone permission missing")
            }
            val recognizer =
                sttCatching("recognizer") { VoskRecognizer(newRecognizer(model)) }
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
            SttSession(
                recognizer,
                record,
                model,
                SystemClock.elapsedRealtime(),
                debugBuild,
                SystemClock::elapsedRealtime,
            )
        }

    private fun closeSession() {
        session.ifPresent(SttSession::close)
        session = null
    }

    private companion object {
        /** The Vosk endpointer of ADR 0008: 5 s to the first word, 0.4 s of silence ends an utterance, 12 s at most. */
        fun newRecognizer(model: Model): Recognizer =
            Recognizer(model, SAMPLE_RATE_HZ.toFloat()).also { recognizer ->
                recognizer.setEndpointerDelays(
                    EndpointerDelays.START_MAX_S,
                    EndpointerDelays.END_S,
                    EndpointerDelays.UTTERANCE_MAX_S,
                )
            }

        const val VOSK_MODEL_ASSET = "vosk-model-small-pl-0.22"
        const val MODEL_TARGET_DIR = "vosk-model"
        const val SAMPLE_RATE_HZ = 16_000

        val sharedLoadExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    }
}

/** Edge: the Vosk [Recognizer] as a [SpeechRecognizer]. */
internal class VoskRecognizer(
    private val recognizer: Recognizer,
) : SpeechRecognizer {
    override fun accept(
        chunk: ShortArray,
        count: Int,
    ): Boolean = recognizer.acceptWaveForm(chunk, count)

    override fun result(): String = recognizer.result

    override fun partialResult(): String = recognizer.partialResult

    override fun reset() = recognizer.reset()

    override fun close() = recognizer.close()
}
