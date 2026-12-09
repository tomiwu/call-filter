package io.github.tomiwu.callfilter.screening

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PollUntilTest {
    private var now = 0L
    private val sleeps = mutableListOf<Long>()

    private fun waiter() =
        PollingWaiter(
            now = { now },
            sleep = { ms ->
                sleeps.add(ms)
                now += ms
            },
        )

    @Test
    fun `a condition that is true at once needs no sleep`() {
        assertTrue(waiter().until(1_000) { true })
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun `a condition that turns true later gives true after some sleeps`() {
        assertTrue(waiter().until(1_000) { now >= 100 })
        assertEquals(listOf(50L, 50L), sleeps)
    }

    @Test
    fun `a condition that never turns true gives false at the limit`() {
        assertFalse(waiter().until(120) { false })
        assertEquals(3, sleeps.size)
    }
}
