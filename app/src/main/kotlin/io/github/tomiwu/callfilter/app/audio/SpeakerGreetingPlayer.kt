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
import io.github.tomiwu.callfilter.core.catchingGreetingStart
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
    private var legacySpeakerphoneActive: Boolean = false

    override fun start(): Either<CallFilterError, Unit> =
        catchingGreetingStart {
            releasePlayer()
            enableSpeakerphone()
            val mediaPlayer = MediaPlayer()
            player = mediaPlayer
            prepare(mediaPlayer)
            val latch = CountDownLatch(1)
            wireFinishHandlers(mediaPlayer, latch)
            finishLatch = latch
            mediaPlayer.start()
        }.onLeft { releasePlayer() }

    override fun awaitFinished(): Either<CallFilterError, Unit> =
        finishLatch
            ?.takeIf { player != null }
            ?.let(::resolvePlaybackFinish)
            ?: CallFilterError.GreetingFinishFailed("playback not started").left()

    private fun enableSpeakerphone() {
        val audioManager = audioManager()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val speaker =
                audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
            if (speaker != null) {
                communicationDeviceActive = audioManager.setCommunicationDevice(speaker)
            }
        } else {
            setSpeakerphoneLegacy(audioManager, on = true)
            legacySpeakerphoneActive = true
        }
    }

    @Suppress("DEPRECATION")
    private fun setSpeakerphoneLegacy(
        audioManager: AudioManager,
        on: Boolean,
    ) {
        audioManager.isSpeakerphoneOn = on
    }

    private fun audioManager(): AudioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun prepare(mediaPlayer: MediaPlayer) {
        mediaPlayer.setAudioAttributes(voiceSpeechAttributes())
        val custom = customGreetingFile(context)
        if (custom.isFile && custom.length() > 0L) {
            mediaPlayer.setDataSource(custom.absolutePath)
        } else {
            context.resources.openRawResourceFd(rawResId).use { descriptor ->
                mediaPlayer.setDataSource(
                    descriptor.fileDescriptor,
                    descriptor.startOffset,
                    descriptor.length,
                )
            }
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
            when {
                error != null -> error.left()
                completed -> Unit.right()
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
        clearSpeakerRoute()
    }

    private fun clearSpeakerRoute() {
        if (communicationDeviceActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager().clearCommunicationDevice()
        }
        if (legacySpeakerphoneActive) {
            setSpeakerphoneLegacy(audioManager(), on = false)
        }
        communicationDeviceActive = false
        legacySpeakerphoneActive = false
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
