package io.github.tomiwu.callfilter.app.audio

import arrow.core.Either
import io.github.tomiwu.callfilter.core.CallFilterError
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

class GreetingTestPlayerTest {
    private class FakePlayback(
        private val fails: Boolean = false,
    ) : Playback {
        val played = mutableListOf<File>()
        var releases = 0

        override fun play(file: File) {
            played += file
            check(!fails) { "cannot play" }
        }

        override fun await(): Either<CallFilterError, Unit> = Either.Right(Unit)

        override fun cancel() = Unit

        override fun release() {
            releases += 1
        }
    }

    private val file = File("greeting.wav")

    @Test
    fun `play starts the greeting file`() {
        val playback = FakePlayback()

        assertEquals(true, GreetingTestPlayer({ file }, { playback }).play().isRight())
        assertEquals(listOf(file), playback.played)
    }

    @Test
    fun `a new play releases the player before`() {
        val first = FakePlayback()
        val second = FakePlayback()
        val queue = ArrayDeque(listOf(first, second))
        val player = GreetingTestPlayer({ file }, { queue.removeFirst() })

        player.play()
        player.play()

        assertEquals(1, first.releases)
        assertEquals(listOf(file), second.played)
    }

    @Test
    fun `a failed play gives a typed error and releases the player`() {
        val playback = FakePlayback(fails = true)

        assertEquals(true, GreetingTestPlayer({ file }, { playback }).play().isLeft())
        assertEquals(1, playback.releases)
    }

    @Test
    fun `stop releases the player once and a second stop does nothing more`() {
        val playback = FakePlayback()
        val player = GreetingTestPlayer({ file }, { playback })
        player.play()

        player.stop()
        player.stop()

        assertEquals(1, playback.releases)
    }
}
