package io.github.tomiwu.callfilter.core

import arrow.core.Either
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DomainModelTest {
    private val fakeNumber = PhoneNumber("+48111000000")

    @Test
    fun `CallerKind covers contact and unknown with a fake number`() {
        assertEquals(CallerKind.Contact, CallerKind.Contact)
        assertEquals(fakeNumber, CallerKind.Unknown(fakeNumber).number)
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
    fun `classifier sealed labels cover drop and pass variants`() {
        assertEquals(
            4,
            listOf(
                SalesCategory.Marketing,
                SalesCategory.Finance,
                SalesCategory.Sales,
                SalesCategory.AutoDialer,
            ).size,
        )
        assertEquals(
            3,
            listOf(
                PassReason.Courier,
                PassReason.KnowsMe,
                PassReason.NewNumber,
            ).size,
        )
    }

    @Test
    fun `each drop category has a short English label`() {
        assertEquals(
            listOf("marketing", "finance", "sales", "auto-dialer"),
            listOf(
                SalesCategory.Marketing,
                SalesCategory.Finance,
                SalesCategory.Sales,
                SalesCategory.AutoDialer,
            ).map { category -> category.label },
        )
    }

    @Test
    fun `Transcript holds trimmed text from invented speech`() {
        val phrase = "Hello, courier here with a parcel for unit nine"
        assertEquals(Either.Right(Transcript(phrase)), transcript(phrase))
        assertEquals(Either.Right(Transcript(phrase)), transcript("  $phrase  "))
    }

    @Test
    fun `blank transcript is InvalidTranscript`() {
        assertEquals(
            Either.Left(CallFilterError.InvalidTranscript("empty")),
            transcript("   "),
        )
    }

    @Test
    fun `phoneNumber accepts invented E164 fakes`() {
        assertEquals(Either.Right(fakeNumber), phoneNumber(fakeNumber.e164))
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
