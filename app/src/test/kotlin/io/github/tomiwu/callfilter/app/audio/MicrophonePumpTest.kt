package io.github.tomiwu.callfilter.app.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

class MicrophonePumpTest {
    /** Gives chunks that count up: the first sample of chunk n is n. Sleeps 1 ms, like a blocking read. */
    private class CountingDevice(
        private val result: (Int) -> Int = { size -> size },
    ) : MicDevice {
        val reads = AtomicInteger()
        val closes = AtomicInteger()

        override fun read(into: ShortArray): Int {
            Thread.sleep(1)
            into.fill(reads.incrementAndGet().toShort())
            return result(into.size)
        }

        override fun close() {
            closes.incrementAndGet()
        }
    }

    private fun waitFor(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(2)
    }

    @Test
    fun `the pump reads without a consumer and keeps only the newest chunks`() {
        val device = CountingDevice()
        MicrophonePump(device, chunkSamples = 4, maxChunks = 3).use { pump ->
            waitFor { device.reads.get() > 20 }
            val into = ShortArray(4)

            assertEquals(4, pump.read(into))
            assertTrue(into[0] > 10, "old chunks were dropped, first sample is ${into[0]}")
        }
    }

    @Test
    fun `a read returns the samples of the device in order`() {
        MicrophonePump(CountingDevice(), chunkSamples = 4, maxChunks = 1_000).use { pump ->
            val first = ShortArray(4).also { into -> pump.read(into) }
            val second = ShortArray(4).also { into -> pump.read(into) }

            assertEquals(1, first[0].toInt())
            assertEquals(2, second[0].toInt())
        }
    }

    @Test
    fun `a small read takes part of a chunk and the next read takes the rest`() {
        MicrophonePump(CountingDevice(), chunkSamples = 4, maxChunks = 1_000).use { pump ->
            val part = ShortArray(3)
            val rest = ShortArray(3)

            assertEquals(3, pump.read(part))
            assertEquals(1, pump.read(rest))
            assertEquals(1, rest[0].toInt())
        }
    }

    @Test
    fun `discard drops the queued chunks`() {
        val device = CountingDevice()
        MicrophonePump(device, chunkSamples = 4, maxChunks = 1_000).use { pump ->
            waitFor { device.reads.get() > 30 }
            pump.discardBuffered()
            val into = ShortArray(4)
            pump.read(into)

            assertTrue(into[0] > 30, "first sample after discard is ${into[0]}")
        }
    }

    @Test
    fun `a device that keeps failing makes read return the error code`() {
        MicrophonePump(CountingDevice { -3 }, badReadLimit = 3, badReadPauseMs = 1, waitMs = 20).use { pump ->
            waitFor { pump.read(ShortArray(4)) < 0 }

            assertEquals(-3, pump.read(ShortArray(4)))
        }
    }

    @Test
    fun `a device that throws counts as a failure`() {
        val failing =
            object : MicDevice {
                override fun read(into: ShortArray): Int = error("dead")

                override fun close() = Unit
            }
        MicrophonePump(failing, badReadLimit = 2, badReadPauseMs = 1, waitMs = 20).use { pump ->
            waitFor { pump.read(ShortArray(4)) < 0 }

            assertEquals(-1, pump.read(ShortArray(4)))
        }
    }

    @Test
    fun `closing stops the reads and closes the device once`() {
        val device = CountingDevice()
        MicrophonePump(device).close()
        val readsAtClose = device.reads.get()
        Thread.sleep(30)

        assertEquals(1, device.closes.get())
        assertEquals(readsAtClose, device.reads.get())
    }

    @Test
    fun `after cancel every read returns the cancel code at once`() {
        MicrophonePump(CountingDevice(), chunkSamples = 4).use { pump ->
            pump.cancel()

            assertEquals(MicrophonePump.CANCELLED, pump.read(ShortArray(4)))
        }
    }

    @Test
    fun `the pump reports one window per ten reads`() {
        val windows = java.util.concurrent.CopyOnWriteArrayList<PumpWindow>()
        val device = CountingDevice()
        MicrophonePump(device, chunkSamples = 4, report = windows::add).use {
            waitFor { windows.size >= 2 }
        }

        assertEquals(10, windows.first().reads)
        assertEquals(0, windows.first().zeroReads)
        assertTrue(windows.first().peak in 1..10)
    }

    @Test
    fun `a window counts reads with only zeros and failed reads apart`() {
        val window =
            PumpWindow()
                .add(ShortArray(4), 4)
                .add(shortArrayOf(0, -300, 5, 0), 4)
                .add(ShortArray(4), -3)

        assertEquals(PumpWindow(reads = 3, zeroReads = 1, failedReads = 1, peak = 300), window)
        assertEquals("reads=3 zeroReads=1 failedReads=1 peak=300", window.text())
    }
}
