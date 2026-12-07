package io.github.tomiwu.callfilter.core

import arrow.core.left
import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class VoskJsonTest {
    @Test
    fun `reads the final text field`() {
        assertEquals(
            "dzień dobry".right(),
            voskText("""{ "text" : "dzień dobry" }""", VoskField.Final),
        )
    }

    @Test
    fun `reads the partial text field`() {
        assertEquals(
            "dzień".right(),
            voskText("""{"partial" : "dzień"}""", VoskField.Partial),
        )
    }

    @Test
    fun `empty text is an empty string`() {
        assertEquals("".right(), voskText("""{ "text" : "" }""", VoskField.Final))
    }

    @Test
    fun `unescapes quotes, backslashes and unicode escapes`() {
        assertEquals(
            "a\"b\\cą\n\t/".right(),
            voskText("""{"text":"a\"b\\cą\n\t\/"}""", VoskField.Final),
        )
    }

    @Test
    fun `keeps an unknown escape letter as is`() {
        assertEquals("q".right(), voskText("""{"text":"\q"}""", VoskField.Final))
    }

    @Test
    fun `reports a missing field`() {
        assertEquals(
            CallFilterError.InvalidTranscript("vosk json has no text field").left(),
            voskText("""{"partial":"x"}""", VoskField.Final),
        )
    }

    @Test
    fun `reports text that is not json`() {
        assertEquals(
            CallFilterError.InvalidTranscript("vosk json has no partial field").left(),
            voskText("garbage", VoskField.Partial),
        )
    }
}
