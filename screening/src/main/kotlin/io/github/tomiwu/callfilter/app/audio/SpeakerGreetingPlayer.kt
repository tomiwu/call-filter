package io.github.tomiwu.callfilter.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import arrow.core.Either
import arrow.core.left
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.app.logWarn
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.ClipSlot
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
        logStep("greeting", "playing ${player.duration} ms of the imported file")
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

/** The check of an imported file ([label] is "greeting" or a clip key): it must exist and have a valid size. */
internal fun clipFileCheck(
    label: String,
    file: File,
): Either<CallFilterError, Unit> =
    if (file.isFile) {
        greetingAssetSizeOk(file.length())
    } else {
        CallFilterError.InvalidGreetingAsset("no $label imported").left()
    }

/** The check of the greeting file: it must exist and have a valid size. */
internal fun greetingFileCheck(file: File): Either<CallFilterError, Unit> = clipFileCheck("greeting", file)

/** A greeting player that can stop its wait when the call ends. */
interface CancellableGreeting : GreetingPlayerPort {
    /** The call ended: the wait for the end of the greeting stops at once. */
    fun cancel()
}

/**
 * Edge: plays one imported file (the greeting or a clip) on the call stream. The greeting player and the
 * clip players share this class, so they use the same route and the same call volume.
 * The call route (speaker) is set by Telecom in TelecomCallControl, not here, so the two do not fight over the route.
 * There is no bundled fallback tone: a tone is not a human voice and the caller does not hear it.
 * [label] names the file in the log. [whenNotReady] says what the flow does without the file.
 */
internal class SpeakerFilePlayer(
    private val label: String,
    private val whenNotReady: String,
    private val file: () -> File,
    private val newPlayback: () -> Playback,
) : CancellableGreeting {
    @Volatile private var playback: Playback = Playback.None

    override fun check(): Either<CallFilterError, Unit> =
        clipFileCheck(label, file())
            .onLeft { logWarn(label, "not ready: ${it.message}. $whenNotReady") }

    override fun start(): Either<CallFilterError, Unit> =
        catchingGreetingStart {
            discardPlayback()
            playback = newPlayback()
            playback.play(file())
        }.onLeft {
            logWarn(label, "start failed: ${it.message}")
            discardPlayback()
        }

    override fun awaitFinished(): Either<CallFilterError, Unit> = playback.await().also { discardPlayback() }

    /** The call ended: the wait for the end of the file stops at once, and the player is released. */
    override fun cancel() = playback.cancel()

    private fun discardPlayback() {
        playback.release()
        playback = Playback.None
    }
}

/** Edge: plays the imported greeting on the call stream. If the file is missing the call is not answered. */
class SpeakerGreetingPlayer internal constructor(
    greetingFile: () -> File,
    newPlayback: () -> Playback,
) : CancellableGreeting by SpeakerFilePlayer(
        "greeting",
        "The call is not answered and keeps ringing.",
        greetingFile,
        newPlayback,
    ) {
    constructor(context: Context) : this({ customGreetingFile(context) }, ::MediaPlayback)
}

/** Edge: plays one extra clip on the call stream. A missing clip follows the rule of its slot (`:core`). */
class SpeakerClipPlayer internal constructor(
    slot: ClipSlot,
    clip: () -> File,
    newPlayback: () -> Playback,
) : CancellableGreeting by SpeakerFilePlayer(
        slot.key,
        "The rule is ${slot.whenMissing}.",
        clip,
        newPlayback,
    ) {
    constructor(context: Context, slot: ClipSlot) : this(slot, { clipFile(context, slot) }, ::MediaPlayback)
}
