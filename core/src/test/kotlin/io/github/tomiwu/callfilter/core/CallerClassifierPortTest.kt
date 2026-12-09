package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CallerClassifierPortTest {
    private val sure = CallerAssessment(CallerCategory.Courier, 0.9, 0.7, NoteSlots.EMPTY)

    private class FakeClassifier(
        private val answer: (String) -> Either<CallFilterError, CallerAssessment>,
    ) : CallerClassifierPort {
        override fun classify(text: String): Either<CallFilterError, CallerAssessment> = answer(text)
    }

    @Test
    fun `the port takes text only and returns an assessment`() {
        val port: CallerClassifierPort = FakeClassifier { sure.right() }
        assertEquals(sure.right(), port.classify("invented text"))
    }

    @Test
    fun `the port returns a typed error and does not throw`() {
        val failure = CallFilterError.InvalidTranscript("blank")
        val port: CallerClassifierPort = FakeClassifier { failure.left() }
        assertEquals(failure.left(), port.classify(""))
    }
}
