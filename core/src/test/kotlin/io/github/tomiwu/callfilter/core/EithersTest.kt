package io.github.tomiwu.callfilter.core

import arrow.core.Either
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EithersTest {
    @Test
    fun `a block that succeeds gives Right`() {
        assertEquals(Either.Right(42), catching("answer") { 42 })
    }

    @Test
    fun `an exception with a message gives Unexpected with that message`() {
        val result = catching("parse") { "x".toInt() }

        assertEquals(
            Either.Left(CallFilterError.Unexpected("parse", "For input string: \"x\"")),
            result,
        )
    }

    @Test
    fun `an exception without a message gives Unexpected with the class name`() {
        val result = catching<Int>("read") { throw IllegalStateException() }

        assertEquals(Either.Left(CallFilterError.Unexpected("read", "IllegalStateException")), result)
    }

    @Test
    fun `Unexpected tells the operation and the reason`() {
        assertEquals("dial failed: no line", CallFilterError.Unexpected("dial", "no line").message)
    }
}
