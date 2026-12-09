package io.github.tomiwu.callfilter.app.audio

import android.content.Context
import android.media.AudioAttributes
import arrow.core.Either
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.catching
import java.io.File

/**
 * Edge: the "Play" test button of the settings screen. It plays the greeting file on the media stream.
 * Nothing is recorded. A new play stops the one before.
 */
internal class GreetingTestPlayer(
    private val greetingFile: () -> File,
    private val newPlayback: () -> Playback,
) {
    constructor(
        context: Context,
    ) : this({ customGreetingFile(context) }, { MediaPlayback(AudioAttributes.USAGE_MEDIA) })

    private var playback: Playback = Playback.None

    fun play(): Either<CallFilterError, Unit> =
        catching("greeting test") {
            stop()
            playback = newPlayback()
            playback.play(greetingFile())
        }.onLeft { stop() }

    fun stop() {
        playback.release()
        playback = Playback.None
    }
}
