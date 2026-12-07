package io.github.tomiwu.callfilter.app.dialer

import arrow.core.left
import arrow.core.right
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.PhoneNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

class CallNumberEdgeTest {
    @ParameterizedTest
    @MethodSource("dialHandleCases")
    fun `dial handle maps to invented e164 numbers`(case: DialHandleCase) {
        assertEquals(case.expected, dialHandleToPhoneNumber(case.handlePart))
    }

    data class DialHandleCase(
        val name: String,
        val handlePart: String?,
        val expected: arrow.core.Either<CallFilterError, PhoneNumber>,
    )

    companion object {
        @JvmStatic
        fun dialHandleCases(): List<DialHandleCase> =
            listOf(
                DialHandleCase(
                    name = "e164 handle",
                    handlePart = "+48111000003",
                    expected = PhoneNumber("+48111000003").right(),
                ),
                DialHandleCase(
                    name = "national digits prefixed",
                    handlePart = "48111000003",
                    expected = PhoneNumber("+48111000003").right(),
                ),
                DialHandleCase(
                    name = "missing handle",
                    handlePart = null,
                    expected = CallFilterError.InvalidPhoneNumber("missing").left(),
                ),
            )
    }
}
