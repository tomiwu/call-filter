package io.github.tomiwu.callfilter.app.audio

import io.github.tomiwu.callfilter.core.CallFilterError
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class VoskModelLoaderTest {
    private class FakeModel : AutoCloseable {
        var closes = 0

        override fun close() {
            closes += 1
        }
    }

    private val models = mutableListOf<FakeModel>()
    private val executor = Executors.newSingleThreadExecutor()
    private val loader = VoskModelLoader({ FakeModel().also(models::add) }, executor)

    @Test
    fun `a model that loads in the background is taken once`() {
        assertEquals(Unit, loader.begin().getOrNull())

        val taken = loader.takeModel().getOrNull()

        assertEquals(models.single(), taken)
        executor.shutdown()
    }

    @Test
    fun `without a begin the model loads at once`() {
        assertEquals(true, loader.takeModel().isRight())
        assertEquals(1, models.size)
        executor.shutdown()
    }

    @Test
    fun `a discard closes a model that is loaded`() {
        loader.begin()
        executor.submit {}.get()

        loader.discard()

        assertEquals(1, models.single().closes)
        executor.shutdown()
    }

    @Test
    fun `a discard cancels a load that is not done`() {
        val gate = CountDownLatch(1)
        executor.submit { gate.await() }
        loader.begin()

        loader.discard()
        gate.countDown()
        executor.submit {}.get()

        assertEquals(0, models.size)
        assertEquals(true, loader.takeModel().isRight())
        executor.shutdown()
    }

    @Test
    fun `a discard with nothing pending does nothing`() {
        loader.discard()

        assertEquals(0, models.size)
        executor.shutdown()
    }

    @Test
    fun `a load that fails is an error value`() {
        val failing = VoskModelLoader<FakeModel>({ throw IllegalStateException("boom") }, executor)

        assertEquals(
            CallFilterError.SpeechToTextFailed("model", "IllegalStateException"),
            failing.takeModel().leftOrNull(),
        )
        executor.shutdown()
    }

    @Test
    fun `a linkage error is an error value too`() {
        val failing = VoskModelLoader<FakeModel>({ throw UnsatisfiedLinkError("no lib") }, executor)

        assertEquals(
            CallFilterError.SpeechToTextFailed("model", "UnsatisfiedLinkError"),
            failing.takeModel().leftOrNull(),
        )
        executor.shutdown()
    }

    @Test
    fun `a discard of a failed load closes nothing`() {
        val failing = VoskModelLoader<FakeModel>({ throw IllegalStateException("boom") }, executor)
        failing.begin()
        executor.submit {}.get()

        failing.discard()

        assertEquals(0, models.size)
        executor.shutdown()
    }
}
