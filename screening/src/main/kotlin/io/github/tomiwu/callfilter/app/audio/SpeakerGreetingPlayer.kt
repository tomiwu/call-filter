package io.github.tomiwu.callfilter.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import arrow.core.Either
import arrow.core.left
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.app.logWarn
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.GreetingPlayerPort
import io.github.tomiwu.callfilter.core.catchingGreetingStart
import io.github.tomiwu.callfilter.core.greetingAssetSizeOk
import java.io.File

/** One greeting playback. [None] stands for no playback. */
internal interface Playback {
    fun play(file: File)

    fun await(): Either<CallFilterError, Unit>

    fun cancel()

    fun release()

    object None : Playback {
        override fun play(file: File) = Unit

        override fun await(): Either<CallFilterError, Unit> =
            CallFilterError.GreetingFinishFailed("playback not started").left()

        override fun cancel() = Unit

        override fun release() = Unit
    }
}

/**
 * Edge: the greeting file, played by one [MediaPlayer]. A call uses the call stream.
 * The test button of the settings screen uses the media stream.
 */
internal class MediaPlayback(
    private val usage: Int,
) : Playback {
    constructor() : this(AudioAttributes.USAGE_VOICE_COMMUNICATION)

    private val player = MediaPlayer()
    private val wait = FinishWait()

    override fun play(file: File) {
        player.setAudioAttributes(speechAttributes(usage))
        player.setDataSource(file.absolutePath)
        player.prepare()
        player.setVolume(FULL_VOLUME, FULL_VOLUME)
        player.setOnCompletionListener { wait.completed() }
        player.setOnErrorListener { _, what, extra ->
            wait.failed(CallFilterError.GreetingFinishFailed("media error what=$what extra=$extra"))
            true
        }
        player.start()
        logStep("greeting", "playing ${player.duration} ms of the imported greeting")
    }

    override fun await(): Either<CallFilterError, Unit> = wait.await().onRight { logStep("greeting", "finished") }

    override fun cancel() = wait.failed(CallFilterError.CallEnded)

    override fun release() {
        player.reset()
        player.release()
    }

    private companion object {
        const val FULL_VOLUME = 1.0f

        fun speechAttributes(usage: Int): AudioAttributes =
            AudioAttributes
                .Builder()
                .setUsage(usage)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
    }
}

/** The check of the greeting file: it must exist and have a valid size. */
internal fun greetingFileCheck(file: File): Either<CallFilterError, Unit> =
    if (file.isFile) {
        greetingAssetSizeOk(file.length())
    } else {
        CallFilterError.InvalidGreetingAsset("no greeting imported").left()
    }

/** A greeting player that can stop its wait when the call ends. */
interface CancellableGreeting : GreetingPlayerPort {
    /** The call ended: the wait for the end of the greeting stops at once. */
    fun cancel()
}

/**
 * Edge: plays the imported greeting on the call stream. The call route (speaker) is set by Telecom
 * in TelecomCallControl, not here, so the two do not fight over the route.
 * There is no bundled fallback tone: a tone is not a human greeting and the caller does not hear it.
 */
class SpeakerGreetingPlayer internal constructor(
    private val greetingFile: () -> File,
    private val newPlayback: () -> Playback,
) : CancellableGreeting {
    constructor(context: Context) : this({ customGreetingFile(context) }, ::MediaPlayback)

    @Volatile private var playback: Playback = Playback.None

    override fun check(): Either<CallFilterError, Unit> =
        greetingFileCheck(greetingFile())
            .onLeft { logWarn("greeting", "not ready: ${it.message}. The call is not answered and keeps ringing.") }

    override fun start(): Either<CallFilterError, Unit> =
        catchingGreetingStart {
            discardPlayback()
            playback = newPlayback()
            playback.play(greetingFile())
        }.onLeft {
            logWarn("greeting", "start failed: ${it.message}")
            discardPlayback()
        }

    override fun awaitFinished(): Either<CallFilterError, Unit> = playback.await().also { discardPlayback() }

    /** The call ended: the wait for the end of the greeting stops at once, and the player is released. */
    override fun cancel() = playback.cancel()

    private fun discardPlayback() {
        playback.release()
        playback = Playback.None
    }
}
