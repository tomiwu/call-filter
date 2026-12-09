package io.github.tomiwu.callfilter.app.audio

import arrow.core.right
import io.github.tomiwu.callfilter.core.CallFilterError
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MicrophoneReadyTest {
    private val sleeps = mutableListOf<Long>()
    private var calls = 0

    @Test
    fun `open works at once with no pause`() {
        val result = openWithRetry(10, 250, sleeps::add) { calls += 1 }

        assertEquals(Unit.right(), result)
        assertEquals(1, calls)
        assertEquals(emptyList<Long>(), sleeps)
    }

    @Test
    fun `open retries after a failed start and then works`() {
        val result =
            openWithRetry(10, 250, sleeps::add) {
                calls += 1
                check(calls >= 3) { "not yet" }
            }

        assertEquals(Unit.right(), result)
        assertEquals(3, calls)
        assertEquals(listOf(250L, 250L), sleeps)
    }

    @Test
    fun `open gives up after the last attempt with the microphone error`() {
        val result =
            openWithRetry(4, 250, sleeps::add) {
                calls += 1
                check(false) { "never" }
            }

        assertEquals(CallFilterError.MicrophoneUnavailable("open failed: IllegalStateException"), result.leftOrNull())
        assertEquals(4, calls)
        assertEquals(3, sleeps.size)
    }

    @Test
    fun `read returns the first count above zero`() {
        val counts = ArrayDeque(listOf(0, 0, 1_600))

        val count = readWithRetry(5, 200, sleeps::add) { counts.removeFirst() }

        assertEquals(1_600, count)
        assertEquals(listOf(200L, 200L), sleeps)
    }

    @Test
    fun `read returns zero when every attempt returns zero`() {
        val count = readWithRetry(3, 200, sleeps::add) { 0 }

        assertEquals(0, count)
        assertEquals(2, sleeps.size)
    }
}
