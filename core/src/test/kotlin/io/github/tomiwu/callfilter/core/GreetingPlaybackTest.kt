package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class GreetingPlaybackTest {
    @Test
    fun `playGreeting succeeds when start and finish succeed`() {
        val player =
            FakeGreetingPlayer(
                startResult = Unit.right(),
                finishResult = Unit.right(),
            )
        assertEquals(Unit.right(), playGreeting(player))
        assertEquals(1, player.startCalls)
        assertEquals(1, player.finishCalls)
    }

    @Test
    fun `playGreeting stops when start fails`() {
        val fail = CallFilterError.GreetingStartFailed("no asset").left()
        val player =
            FakeGreetingPlayer(
                startResult = fail,
                finishResult = Unit.right(),
            )
        assertEquals(fail, playGreeting(player))
        assertEquals(1, player.startCalls)
        assertEquals(0, player.finishCalls)
    }

    @Test
    fun `playGreeting reports finish failure`() {
        val fail = CallFilterError.GreetingFinishFailed("stopped").left()
        val player =
            FakeGreetingPlayer(
                startResult = Unit.right(),
                finishResult = fail,
            )
        assertEquals(fail, playGreeting(player))
    }

    @Test
    fun `catchingGreetingStart returns the value when the block succeeds`() {
        assertEquals(7.right(), catchingGreetingStart { 7 })
    }

    @Test
    fun `catchingGreetingStart maps an exception to GreetingStartFailed`() {
        assertEquals(
            CallFilterError.GreetingStartFailed("no codec").left(),
            catchingGreetingStart { error("no codec") },
        )
    }

    @Test
    fun `greeting asset size rejects empty and oversized files`() {
        assertEquals(
            CallFilterError.InvalidGreetingAsset("byte count must be positive").left(),
            greetingAssetSizeOk(0),
        )
        assertEquals(
            CallFilterError.InvalidGreetingAsset("byte count above budget").left(),
            greetingAssetSizeOk(GREETING_ASSET_MAX_BYTES + 1),
        )
    }

    @Test
    fun `greeting asset size accepts placeholder budget`() {
        assertEquals(Unit.right(), greetingAssetSizeOk(1))
        assertEquals(Unit.right(), greetingAssetSizeOk(GREETING_ASSET_MAX_BYTES))
    }

    private class FakeGreetingPlayer(
        private val startResult: Either<CallFilterError, Unit>,
        private val finishResult: Either<CallFilterError, Unit>,
    ) : GreetingPlayerPort {
        var startCalls = 0
        var finishCalls = 0

        override fun check(): Either<CallFilterError, Unit> = Unit.right()

        override fun start(): Either<CallFilterError, Unit> {
            startCalls += 1
            return startResult
        }

        override fun awaitFinished(): Either<CallFilterError, Unit> {
            finishCalls += 1
            return finishResult
        }
    }
}
