package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.none
import arrow.core.some
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OfflineClassifierTest {
    @Test
    fun `classifier step table`() {
        cases.forEach { case ->
            val actual = offlineClassifierStep(case.initial, case.event)
            assertEquals(case.expected, actual, case.name)
        }
    }

    @Test
    fun `live transcript grows until pass decision`() {
        val afterGreeting =
            offlineClassifierStep(
                OfflineClassifierState.Listening,
                OfflineClassifierEvent.TranscriptHeard(
                    "witam dzwonię w sprawie",
                    listenedMs = 1_500,
                ),
            )
        assertEquals(Either.Right(OfflineClassifierState.Listening), afterGreeting)

        val decided =
            offlineClassifierStep(
                OfflineClassifierState.Listening,
                OfflineClassifierEvent.TranscriptHeard(
                    "witam dzwonię w sprawie kuriera i paczki testowej",
                    listenedMs = 2_500,
                ),
            )
        assertEquals(
            Either.Right(
                OfflineClassifierState.Decided(CallDecision.Pass(PassReason.Courier)),
            ),
            decided,
        )
    }

    @Test
    fun `decided state ignores further events`() {
        val decided =
            OfflineClassifierState.Decided(
                CallDecision.Drop(SalesCategory.Marketing),
            )
        val followUp =
            offlineClassifierStep(
                decided,
                OfflineClassifierEvent.TranscriptHeard(
                    "kurier z paczką testową",
                    listenedMs = 3_000,
                ),
            )
        assertEquals(Either.Right(decided), followUp)
    }

    @Test
    fun `terminal state exposes decision only when decided`() {
        assertEquals(none<CallDecision>(), OfflineClassifierState.Listening.callDecision())
        assertEquals(
            CallDecision.Pass(PassReason.NewNumber).some(),
            OfflineClassifierState.Decided(CallDecision.Pass(PassReason.NewNumber)).callDecision(),
        )
    }

    private data class Case(
        val name: String,
        val initial: OfflineClassifierState,
        val event: OfflineClassifierEvent,
        val expected: Either<CallFilterError, OfflineClassifierState>,
    )

    private companion object {
        val cases =
            listOf(
                Case(
                    name = "invented marketing phrase drops as marketing",
                    initial = OfflineClassifierState.Listening,
                    event =
                        OfflineClassifierEvent.TranscriptHeard(
                            "dzień dobry mamy promocję na abonament testowy",
                            listenedMs = 2_000,
                        ),
                    expected =
                        Either.Right(
                            OfflineClassifierState.Decided(
                                CallDecision.Drop(SalesCategory.Marketing),
                            ),
                        ),
                ),
                Case(
                    name = "invented finance phrase drops as finance",
                    initial = OfflineClassifierState.Listening,
                    event =
                        OfflineClassifierEvent.TranscriptHeard(
                            "informacja z banku testowego o kredycie konsumenckim",
                            listenedMs = 2_000,
                        ),
                    expected =
                        Either.Right(
                            OfflineClassifierState.Decided(
                                CallDecision.Drop(SalesCategory.Finance),
                            ),
                        ),
                ),
                Case(
                    name = "invented sales phrase drops as sales",
                    initial = OfflineClassifierState.Listening,
                    event =
                        OfflineClassifierEvent.TranscriptHeard(
                            "przedstawiam ofertę ubezpieczenia na życie testowego",
                            listenedMs = 2_000,
                        ),
                    expected =
                        Either.Right(
                            OfflineClassifierState.Decided(
                                CallDecision.Drop(SalesCategory.Sales),
                            ),
                        ),
                ),
                Case(
                    name = "invented courier phrase passes as courier",
                    initial = OfflineClassifierState.Listening,
                    event =
                        OfflineClassifierEvent.TranscriptHeard(
                            "kurier z paczką testową pod fikcyjny adres",
                            listenedMs = 2_000,
                        ),
                    expected =
                        Either.Right(
                            OfflineClassifierState.Decided(
                                CallDecision.Pass(PassReason.Courier),
                            ),
                        ),
                ),
                Case(
                    name = "invented knows-me phrase passes as knows me",
                    initial = OfflineClassifierState.Listening,
                    event =
                        OfflineClassifierEvent.TranscriptHeard(
                            "cześć to znajomy z wymyślonej uczelni",
                            listenedMs = 2_000,
                        ),
                    expected =
                        Either.Right(
                            OfflineClassifierState.Decided(
                                CallDecision.Pass(PassReason.KnowsMe),
                            ),
                        ),
                ),
                Case(
                    name = "invented new-number phrase passes as new number",
                    initial = OfflineClassifierState.Listening,
                    event =
                        OfflineClassifierEvent.TranscriptHeard(
                            "dzwonię z nowego numeru testowego telefonu",
                            listenedMs = 2_000,
                        ),
                    expected =
                        Either.Right(
                            OfflineClassifierState.Decided(
                                CallDecision.Pass(PassReason.NewNumber),
                            ),
                        ),
                ),
                Case(
                    name = "pass label wins when both pass and finance cues appear",
                    initial = OfflineClassifierState.Listening,
                    event =
                        OfflineClassifierEvent.TranscriptHeard(
                            "kurier z paczką i przypadkowe słowo bank testowy",
                            listenedMs = 2_000,
                        ),
                    expected =
                        Either.Right(
                            OfflineClassifierState.Decided(
                                CallDecision.Pass(PassReason.Courier),
                            ),
                        ),
                ),
                Case(
                    name = "unclear speech under timeout stays listening",
                    initial = OfflineClassifierState.Listening,
                    event =
                        OfflineClassifierEvent.TranscriptHeard(
                            "halo halo czy ktoś tam jest",
                            listenedMs = 3_000,
                        ),
                    expected = Either.Right(OfflineClassifierState.Listening),
                ),
                Case(
                    name = "unclear speech at timeout drops as sales default",
                    initial = OfflineClassifierState.Listening,
                    event =
                        OfflineClassifierEvent.TranscriptHeard(
                            "halo halo czy ktoś tam jest",
                            listenedMs = CLASSIFIER_UNCLEAR_TIMEOUT_MS,
                        ),
                    expected =
                        Either.Right(
                            OfflineClassifierState.Decided(CLASSIFIER_UNCLEAR_DEFAULT),
                        ),
                ),
                Case(
                    name = "listen timeout event drops unclear as sales default",
                    initial = OfflineClassifierState.Listening,
                    event = OfflineClassifierEvent.ListenTimeout(CLASSIFIER_UNCLEAR_TIMEOUT_MS),
                    expected =
                        Either.Right(
                            OfflineClassifierState.Decided(CLASSIFIER_UNCLEAR_DEFAULT),
                        ),
                ),
                Case(
                    name = "empty partial transcript keeps listening",
                    initial = OfflineClassifierState.Listening,
                    event =
                        OfflineClassifierEvent.TranscriptHeard(
                            "   ",
                            listenedMs = 1_000,
                        ),
                    expected = Either.Right(OfflineClassifierState.Listening),
                ),
                Case(
                    name = "negative listened duration on transcript is invalid",
                    initial = OfflineClassifierState.Listening,
                    event =
                        OfflineClassifierEvent.TranscriptHeard(
                            "kurier testowy",
                            listenedMs = -1,
                        ),
                    expected =
                        Either.Left(
                            CallFilterError.InvalidClassifierListen(
                                "listened duration -1 ms must be non-negative",
                            ),
                        ),
                ),
                Case(
                    name = "negative listened duration on timeout is invalid",
                    initial = OfflineClassifierState.Listening,
                    event = OfflineClassifierEvent.ListenTimeout(-1),
                    expected =
                        Either.Left(
                            CallFilterError.InvalidClassifierListen(
                                "listened duration -1 ms must be non-negative",
                            ),
                        ),
                ),
                Case(
                    name = "timeout before configured limit stays listening",
                    initial = OfflineClassifierState.Listening,
                    event =
                        OfflineClassifierEvent.ListenTimeout(CLASSIFIER_UNCLEAR_TIMEOUT_MS - 1),
                    expected = Either.Right(OfflineClassifierState.Listening),
                ),
            )
    }
}
