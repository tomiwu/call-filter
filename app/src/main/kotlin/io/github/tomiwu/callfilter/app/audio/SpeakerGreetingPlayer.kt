package io.github.tomiwu.callfilter.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import arrow.core.Either
import arrow.core.left
import arrow.core.right
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.app.logWarn
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.GreetingPlayerPort
import io.github.tomiwu.callfilter.core.catchingGreetingStart
import io.github.tomiwu.callfilter.core.greetingAssetSizeOk
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Edge: plays the imported greeting on the call stream. The call route (speaker) is set by Telecom
 * in TelecomCallControl, not here, so the two do not fight over the route.
 * There is no bundled fallback tone: a tone is not a human greeting and the caller does not hear it.
 */
class SpeakerGreetingPlayer(
    private val context: Context,
) : GreetingPlayerPort {
    private var player: MediaPlayer? = null

    @Volatile private var finishLatch: CountDownLatch? = null

    @Volatile private var finishError: CallFilterError? = null

    override fun check(): Either<CallFilterError, Unit> =
        customGreetingFile(context)
            .let { file ->
                if (file.isFile) {
                    greetingAssetSizeOk(file.length())
                } else {
                    CallFilterError.InvalidGreetingAsset("no greeting imported").left()
                }
            }.onLeft { logWarn("greeting", "not ready: ${it.message}. The call is not answered and keeps ringing.") }

    override fun start(): Either<CallFilterError, Unit> =
        catchingGreetingStart {
            releasePlayer()
            val mediaPlayer = MediaPlayer()
            player = mediaPlayer
            mediaPlayer.setAudioAttributes(voiceSpeechAttributes())
            mediaPlayer.setDataSource(customGreetingFile(context).absolutePath)
            mediaPlayer.prepare()
            mediaPlayer.setVolume(FULL_VOLUME, FULL_VOLUME)
            val latch = CountDownLatch(1)
            wireFinishHandlers(mediaPlayer, latch)
            finishLatch = latch
            mediaPlayer.start()
            logStep("greeting", "playing ${mediaPlayer.duration} ms of the imported greeting")
        }.onLeft {
            logWarn("greeting", "start failed: ${it.message}")
            releasePlayer()
        }

    override fun awaitFinished(): Either<CallFilterError, Unit> =
        finishLatch
            ?.takeIf { player != null }
            ?.let(::resolvePlaybackFinish)
            ?: CallFilterError.GreetingFinishFailed("playback not started").left()

    /** The call ended: the wait for the end of the greeting stops at once, and the player is released. */
    fun cancel() {
        finishError = CallFilterError.CallEnded
        finishLatch?.countDown()
    }

    private fun wireFinishHandlers(
        mediaPlayer: MediaPlayer,
        latch: CountDownLatch,
    ) {
        mediaPlayer.setOnCompletionListener { latch.countDown() }
        mediaPlayer.setOnErrorListener { _, what, extra ->
            finishError =
                CallFilterError.GreetingFinishFailed("media error what=$what extra=$extra")
            latch.countDown()
            true
        }
    }

    private fun resolvePlaybackFinish(latch: CountDownLatch): Either<CallFilterError, Unit> =
        latch.await(FINISH_TIMEOUT_MS, TimeUnit.MILLISECONDS).let { completed ->
            val error = finishError
            releasePlayer()
            when {
                error != null -> error.left()
                completed -> Unit.right().also { logStep("greeting", "finished") }
                else -> CallFilterError.GreetingFinishFailed("timed out after ${FINISH_TIMEOUT_MS}ms").left()
            }
        }

    private fun releasePlayer() {
        player?.run {
            reset()
            release()
        }
        player = null
        finishLatch = null
        finishError = null
    }

    private companion object {
        const val FINISH_TIMEOUT_MS = 60_000L
        const val FULL_VOLUME = 1.0f

        fun voiceSpeechAttributes(): AudioAttributes =
            AudioAttributes
                .Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
    }
}
