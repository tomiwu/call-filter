package io.github.tomiwu.callfilter.app.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SharedMicrophoneTest {
    private class FakeDevice : MicDevice {
        @Volatile var reads = 0

        @Volatile var closes = 0

        override fun read(into: ShortArray): Int {
            Thread.sleep(1)
            reads += 1
            into.fill(1)
            return into.size
        }

        override fun close() {
            closes += 1
        }
    }

    private val devices = mutableListOf<FakeDevice>()
    private val microphone = SharedMicrophone(openDevice = { FakeDevice().also(devices::add) })

    @Test
    fun `the device opens on the first read and not before`() {
        microphone.lease()
        assertEquals(0, devices.size)

        microphone.lease().read(ShortArray(4))
        assertEquals(1, devices.size)
        microphone.close()
    }

    @Test
    fun `two leases in one call read from one device`() {
        microphone.lease().read(ShortArray(4))
        microphone.lease().read(ShortArray(4))

        assertEquals(1, devices.size)
        microphone.close()
    }

    @Test
    fun `closing a lease keeps the device open`() {
        val first = microphone.lease().also { lease -> lease.read(ShortArray(4)) }
        first.close()
        microphone.lease().read(ShortArray(4))

        assertEquals(0, devices.single().closes)
        microphone.close()
    }

    @Test
    fun `closing the call microphone closes the device once`() {
        microphone.lease().read(ShortArray(4))
        microphone.close()
        microphone.close()

        assertEquals(1, devices.single().closes)
    }

    @Test
    fun `discard does nothing before the device is open and works after`() {
        microphone.discardBuffered()
        assertEquals(0, devices.size)

        microphone.open()
        microphone.discardBuffered()
        assertEquals(1, devices.size)
        microphone.close()
    }

    @Test
    fun `open starts the device before the first read and the reads then use the same device`() {
        microphone.open()
        microphone.open()
        microphone.lease().read(ShortArray(4))

        assertEquals(1, devices.size)
        microphone.close()
    }

    @Test
    fun `a new call microphone opens a new device after the old one closed`() {
        microphone.lease().read(ShortArray(4))
        microphone.close()
        microphone.lease().read(ShortArray(4))

        assertEquals(2, devices.size)
        microphone.close()
    }

    @Test
    fun `cancel makes the reads of an open microphone stop with the cancel code`() {
        microphone.cancel()
        microphone.open()
        microphone.cancel()

        assertEquals(MicrophonePump.CANCELLED, microphone.lease().read(ShortArray(4)))
        microphone.close()
    }
}
