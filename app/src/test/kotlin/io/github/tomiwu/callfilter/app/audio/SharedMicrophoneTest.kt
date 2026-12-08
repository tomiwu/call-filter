package io.github.tomiwu.callfilter.app.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SharedMicrophoneTest {
    private class FakeDevice : MicDevice {
        var reads = 0
        var restarts = 0
        var closes = 0

        override fun read(into: ShortArray): Int = into.size.also { reads += 1 }

        override fun restart() {
            restarts += 1
        }

        override fun close() {
            closes += 1
        }
    }

    private val devices = mutableListOf<FakeDevice>()
    private val microphone = SharedMicrophone { FakeDevice().also(devices::add) }

    @Test
    fun `the device opens on the first read and not before`() {
        microphone.lease()
        assertEquals(0, devices.size)

        microphone.lease().read(ShortArray(4))
        assertEquals(1, devices.size)
    }

    @Test
    fun `two leases in one call read from one device`() {
        microphone.lease().read(ShortArray(4))
        microphone.lease().read(ShortArray(4))

        assertEquals(1, devices.size)
        assertEquals(2, devices.single().reads)
    }

    @Test
    fun `closing a lease keeps the device open`() {
        val first = microphone.lease().also { lease -> lease.read(ShortArray(4)) }
        first.close()
        microphone.lease().read(ShortArray(4))

        assertEquals(0, devices.single().closes)
    }

    @Test
    fun `closing the call microphone closes the device once`() {
        microphone.lease().read(ShortArray(4))
        microphone.close()
        microphone.close()

        assertEquals(1, devices.single().closes)
    }

    @Test
    fun `restart drops old samples on an open device and does nothing before the first read`() {
        microphone.restart()
        assertEquals(0, devices.size)

        microphone.lease().read(ShortArray(4))
        microphone.restart()
        assertEquals(1, devices.single().restarts)
    }

    @Test
    fun `a new call microphone opens a new device after the old one closed`() {
        microphone.lease().read(ShortArray(4))
        microphone.close()
        microphone.lease().read(ShortArray(4))

        assertEquals(2, devices.size)
    }
}
