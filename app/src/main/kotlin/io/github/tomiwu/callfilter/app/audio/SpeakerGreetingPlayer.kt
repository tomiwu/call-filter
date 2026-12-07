package io.github.tomiwu.callfilter.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import arrow.core.Either
import arrow.core.left
import arrow.core.right
import io.github.tomiwu.callfilter.R
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.GreetingPlayerPort
import io.github.tomiwu.callfilter.core.catching
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SpeakerGreetingPlayer(
    private val context: Context,
    private val rawResId: Int = R.raw.greeting_placeholder,
) : GreetingPlayerPort {
    private var player: MediaPlayer? = null
    private var finishLatch: CountDownLatch? = null
    private var finishError: CallFilterError? = null
    private var communicationDeviceActive: Boolean = false

    override fun start(): Either<CallFilterError, Unit> =
        catching("greeting start") {
            releasePlayer()
            enableSpeakerphone()
            val mediaPlayer = preparedGreetingPlayer()
            val latch = CountDownLatch(1)
            wireFinishHandlers(mediaPlayer, latch)
            player = mediaPlayer
            finishLatch = latch
            finishError = null
            mediaPlayer.start()
        }

    override fun awaitFinished(): Either<CallFilterError, Unit> =
        when (val latch = finishLatch) {
            null -> {
                CallFilterError.GreetingFinishFailed("playback not started").left()
            }

            else -> {
                when (player) {
                    null -> CallFilterError.GreetingFinishFailed("playback not started").left()
                    else -> resolvePlaybackFinish(latch)
                }
            }
        }

    private fun enableSpeakerphone() {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val speaker =
                audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
            if (speaker != null) {
                communicationDeviceActive = audioManager.setCommunicationDevice(speaker)
            }
        } else {
            setSpeakerphoneLegacy(audioManager)
        }
    }

    @Suppress("DEPRECATION")
    private fun setSpeakerphoneLegacy(audioManager: AudioManager) {
        audioManager.isSpeakerphoneOn = true
    }

    private fun preparedGreetingPlayer(): MediaPlayer =
        MediaPlayer().also { mediaPlayer ->
            mediaPlayer.setAudioAttributes(voiceSpeechAttributes())
            context.resources.openRawResourceFd(rawResId).use { descriptor ->
                mediaPlayer.setDataSource(
                    descriptor.fileDescriptor,
                    descriptor.startOffset,
                    descriptor.length,
                )
            }
            mediaPlayer.prepare()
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
            error?.left() ?: finishEither(completed)
        }

    private fun finishEither(completed: Boolean): Either<CallFilterError, Unit> =
        if (completed) {
            Unit.right()
        } else {
            CallFilterError.GreetingFinishFailed("timed out after ${FINISH_TIMEOUT_MS}ms").left()
        }

    private fun releasePlayer() {
        player?.run {
            reset()
            release()
        }
        player = null
        finishLatch = null
        finishError = null
        clearSpeakerRoute()
    }

    private fun clearSpeakerRoute() {
        if (communicationDeviceActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager.clearCommunicationDevice()
        }
        communicationDeviceActive = false
    }

    private companion object {
        const val FINISH_TIMEOUT_MS = 60_000L

        fun voiceSpeechAttributes(): AudioAttributes =
            AudioAttributes
                .Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
    }
}
