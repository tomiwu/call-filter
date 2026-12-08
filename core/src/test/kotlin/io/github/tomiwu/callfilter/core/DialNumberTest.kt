package io.github.tomiwu.callfilter.core

import arrow.core.left
import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class DialNumberTest {
    @ParameterizedTest
    @CsvSource(
        "111000009, +48111000009",
        "111 000 009, +48111000009",
        "111-000-009, +48111000009",
        "'(111) 000.009', +48111000009",
        "48111000009, +48111000009",
        "+48111000009, +48111000009",
        "+48 111 000 009, +48111000009",
        "0048111000009, +48111000009",
        "+4930123456, +4930123456",
        "004930123456, +4930123456",
        "112, 112",
        "1234, 1234",
        "*100#, *100#",
        "#31#111000009, #31#111000009",
    )
    fun `a typed number becomes a dial string with invented numbers`(
        typed: String,
        expected: String,
    ) {
        assertEquals(DialString(expected).right(), normalizeDialNumber(typed))
    }

    @ParameterizedTest
    @CsvSource("'', empty", "'   ', empty", "'12a45', characters", "'12+45', characters", "'+', characters")
    fun `a bad entry gives an error that holds no number`(
        typed: String,
        reason: String,
    ) {
        assertEquals(CallFilterError.InvalidPhoneNumber(reason).left(), normalizeDialNumber(typed))
    }

    @Test
    fun `the dial pad has twelve keys and a plus key, and each key can start a number`() {
        val keys = DIAL_PAD_ROWS.flatten()
        assertEquals(13, keys.size)
        assertEquals(true, keys.all { key -> normalizeDialNumber(key + "1").isRight() })
    }
}
