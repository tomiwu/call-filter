package io.github.tomiwu.callfilter.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class GreetingSummaryTest {
    @Test
    fun `a duration shows seconds with one decimal`() {
        assertEquals("3.2 s", formatDuration(3_250))
        assertEquals("0.0 s", formatDuration(40))
        assertEquals("12.0 s", formatDuration(12_000))
    }

    @Test
    fun `the summary shows the stored name and the length`() {
        assertEquals("hello.wav (3.2 s)", greetingSummary("hello.wav", "greeting.wav", 3_250))
    }

    @Test
    fun `a blank stored name falls back to the file name`() {
        assertEquals("greeting.wav (1.5 s)", greetingSummary("  ", "greeting.wav", 1_500))
    }

    @Test
    fun `an unknown length shows the name only`() {
        assertEquals("hello.wav", greetingSummary("hello.wav", "greeting.wav", 0))
    }
}
