package io.github.tomiwu.callfilter.app.audio

import io.github.tomiwu.callfilter.app.FakeContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PcmSourceTest {
    private class Silence : PcmSource {
        override fun read(into: ShortArray): Int = 0

        override fun close() = Unit
    }

    @Test
    fun `little-endian bytes become signed samples and the rest is silence`() {
        val into = ShortArray(4) { 9 }

        decodePcm16(byteArrayOf(0x34, 0x12, 0xFE.toByte(), 0xFF.toByte(), 7, 7, 7, 7), 5, into)

        assertEquals(listOf<Short>(0x1234, -2, 0, 0), into.toList())
    }

    @Test
    fun `the file source plays at real time speed and then gives silence`() {
        var now = 0L
        val sleeps = mutableListOf<Long>()
        val source = FilePcmSource(byteArrayOf(1, 0, 2, 0).inputStream(), { now }, sleeps::add)
        val into = ShortArray(2)

        assertEquals(2, source.read(into))
        assertEquals(listOf<Short>(1, 2), into.toList())
        now = 1_000
        assertEquals(2, source.read(into))
        assertEquals(listOf<Short>(0, 0), into.toList())
        assertEquals(listOf(0L, 0L).size, sleeps.size)
        assertEquals(0L, sleeps.last())
        source.close()
    }

    @Test
    fun `the file source waits when it is ahead of the clock`() {
        val sleeps = mutableListOf<Long>()
        val source = FilePcmSource(ByteArray(3_200).inputStream(), { 0L }, sleeps::add)

        source.read(ShortArray(1_600))

        assertEquals(listOf(100L), sleeps)
    }

    @Test
    fun `a debug build reads the test file of the harness`(
        @TempDir dir: File,
    ) {
        File(dir, "e2e").mkdirs()
        File(dir, "e2e/before.pcm").writeBytes(byteArrayOf(5, 0))
        val into = ShortArray(1)

        openPcmSource(FakeContext(dir = dir), "before") { Silence() }.use { source -> source.read(into) }

        assertEquals(5.toShort(), into[0])
    }

    @Test
    fun `without a test file the real microphone is used`(
        @TempDir dir: File,
    ) {
        val microphone = Silence()

        assertSame(microphone, openPcmSource(FakeContext(dir = dir), "before") { microphone })
    }
}
