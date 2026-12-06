package io.github.tomiwu.callfilter.core

import arrow.core.Either
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DomainModelTest {
    private val fakeNumber = PhoneNumber("+48111000000")

    @Test
    fun `CallerKind covers contact and unknown with a fake number`() {
        val contact: CallerKind = CallerKind.Contact
        val unknown: CallerKind = CallerKind.Unknown(fakeNumber)

        assertTrue(contact is CallerKind.Contact)
        assertEquals(fakeNumber, (unknown as CallerKind.Unknown).number)
    }

    @Test
    fun `CallDecision covers ring drop and pass`() {
        assertEquals(CallDecision.Ring, CallDecision.Ring)
        assertEquals(
            CallDecision.Drop(SalesCategory.Marketing),
            CallDecision.Drop(SalesCategory.Marketing),
        )
        assertEquals(
            CallDecision.Pass(PassReason.Courier),
            CallDecision.Pass(PassReason.Courier),
        )
    }

    @Test
    fun `SalesCategory lists drop categories from the classifier`() {
        val categories: List<SalesCategory> =
            listOf(
                SalesCategory.Marketing,
                SalesCategory.Finance,
                SalesCategory.Sales,
            )

        assertEquals(3, categories.size)
    }

    @Test
    fun `PassReason lists pass categories from the classifier`() {
        val reasons: List<PassReason> =
            listOf(
                PassReason.Courier,
                PassReason.KnowsMe,
                PassReason.NewNumber,
            )

        assertEquals(3, reasons.size)
    }

    @Test
    fun `Transcript holds text only from invented speech`() {
        val phrase = "Hello, courier here with a parcel for unit nine"
        val result = transcript(phrase)

        assertEquals(Either.Right(Transcript(phrase)), result)
    }

    @Test
    fun `blank transcript is InvalidTranscript`() {
        val result = transcript("   ")

        assertEquals(
            Either.Left(CallFilterError.InvalidTranscript("empty")),
            result,
        )
    }

    @Test
    fun `phoneNumber accepts invented E164 fakes`() {
        assertEquals(Either.Right(PhoneNumber("+48111000000")), phoneNumber("+48111000000"))
    }

    @Test
    fun `phoneNumber rejects missing plus prefix`() {
        assertEquals(
            Either.Left(CallFilterError.InvalidPhoneNumber("48111000000")),
            phoneNumber("48111000000"),
        )
    }

    @Test
    fun `domain errors name the field`() {
        assertEquals(
            "invalid phone number: 48111000000",
            CallFilterError.InvalidPhoneNumber("48111000000").message,
        )
        assertEquals(
            "invalid transcript: empty",
            CallFilterError.InvalidTranscript("empty").message,
        )
    }
}
