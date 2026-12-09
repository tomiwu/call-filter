package io.github.tomiwu.callfilter.app.audio

import arrow.core.Either
import arrow.core.right
import io.github.tomiwu.callfilter.app.FakeContext
import io.github.tomiwu.callfilter.core.CallFilterError
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SpeakerGreetingPlayerTest {
    private class FakePlayback(
        private val log: MutableList<String>,
        private val failOnPlay: Boolean = false,
    ) : Playback {
        private val wait = FinishWait(timeoutMs = 10)

        override fun play(file: File) {
            log += "play"
            check(!failOnPlay) { "no media" }
            wait.completed()
        }

        override fun await(): Either<CallFilterError, Unit> = wait.await()

        override fun cancel() = wait.failed(CallFilterError.CallEnded)

        override fun release() {
            log += "release"
        }
    }

    private val log = mutableListOf<String>()
    private val file = File("greeting.wav")

    private fun player(failOnPlay: Boolean = false) = SpeakerGreetingPlayer({ file }, { FakePlayback(log, failOnPlay) })

    @Test
    fun `a playback that ends well ends the wait and is released`() {
        val player = player()

        assertEquals(Unit.right(), player.start())
        assertEquals(Unit.right(), player.awaitFinished())
        assertEquals(listOf("play", "release"), log)
    }

    @Test
    fun `a start that fails releases the playback and the wait gives an error`() {
        val player = player(failOnPlay = true)

        assertEquals(true, player.start().isLeft())
        assertEquals(true, player.awaitFinished().isLeft())
        assertEquals(listOf("play", "release"), log)
    }

    @Test
    fun `the wait without a start is an error`() {
        assertEquals(
            CallFilterError.GreetingFinishFailed("playback not started"),
            player().awaitFinished().leftOrNull(),
        )
    }

    @Test
    fun `cancel ends the wait with the call ended error`() {
        val player = player()
        player.start()

        player.cancel()

        assertEquals(CallFilterError.CallEnded, player.awaitFinished().leftOrNull())
    }

    @Test
    fun `cancel without a playback does nothing`() {
        player().cancel()

        assertEquals(emptyList<String>(), log)
    }

    @Test
    fun `the check fails without a file and passes with one`(
        @TempDir dir: File,
    ) {
        val missing = SpeakerGreetingPlayer({ File(dir, "none.wav") }, { Playback.None })
        val present = File(dir, "greeting.wav").apply { writeBytes(ByteArray(100)) }

        assertEquals(CallFilterError.InvalidGreetingAsset("no greeting imported"), missing.check().leftOrNull())
        assertEquals(true, greetingFileCheck(present).isRight())
        assertEquals(true, SpeakerGreetingPlayer(FakeContext(dir = dir)).check().isRight())
    }

    @Test
    fun `the None playback plays nothing and has no end to wait for`() {
        assertEquals(Unit, Playback.None.play(file))
        assertEquals(true, Playback.None.await().isLeft())
    }
}
