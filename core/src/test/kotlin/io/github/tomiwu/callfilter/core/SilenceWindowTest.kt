package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.none
import arrow.core.some
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SilenceWindowTest {
    @Test
    fun `silence window decision table`() {
        cases.forEach { case ->
            val actual = silenceWindowDecision(case.requiredSilenceMs, case.events)
            assertEquals(case.expected, actual, case.name)
        }
    }

    @Test
    fun `hang up if robocall maps only the drop outcome to CallDecision`() {
        assertEquals(none<CallDecision>(), SilenceWindowOutcome.PlayGreeting.hangUpIfRobocall())
        assertEquals(
            CallDecision.Drop(SalesCategory.AutoDialer).some(),
            SilenceWindowOutcome.DropObviousRobocall.hangUpIfRobocall(),
        )
    }

    private data class Case(
        val name: String,
        val requiredSilenceMs: Long,
        val events: List<PostAnswerTimingEvent>,
        val expected: Either<CallFilterError, SilenceWindowOutcome>,
    )

    private companion object {
        val cases =
            listOf(
                Case(
                    name = "one second silence when one second is required plays greeting",
                    requiredSilenceMs = 1_000,
                    events = listOf(PostAnswerTimingEvent.Silence(1_000)),
                    expected = Either.Right(SilenceWindowOutcome.PlayGreeting),
                ),
                Case(
                    name = "two silence chunks that sum to required plays greeting",
                    requiredSilenceMs = 1_500,
                    events =
                        listOf(
                            PostAnswerTimingEvent.Silence(700),
                            PostAnswerTimingEvent.Silence(800),
                        ),
                    expected = Either.Right(SilenceWindowOutcome.PlayGreeting),
                ),
                Case(
                    name = "obvious auto-dialer before wait ends drops",
                    requiredSilenceMs = 2_000,
                    events =
                        listOf(
                            PostAnswerTimingEvent.Silence(400),
                            PostAnswerTimingEvent.RemoteSpeech(RemoteSpeechPattern.ObviousAutoDialer),
                        ),
                    expected = Either.Right(SilenceWindowOutcome.DropObviousRobocall),
                ),
                Case(
                    name = "non-robocall speech resets silence then greeting after enough silence",
                    requiredSilenceMs = 1_000,
                    events =
                        listOf(
                            PostAnswerTimingEvent.Silence(600),
                            PostAnswerTimingEvent.RemoteSpeech(RemoteSpeechPattern.Other),
                            PostAnswerTimingEvent.Silence(1_000),
                        ),
                    expected = Either.Right(SilenceWindowOutcome.PlayGreeting),
                ),
                Case(
                    name = "robocall at answer offset zero drops even without prior silence",
                    requiredSilenceMs = 3_000,
                    events =
                        listOf(
                            PostAnswerTimingEvent.RemoteSpeech(RemoteSpeechPattern.ObviousAutoDialer),
                        ),
                    expected = Either.Right(SilenceWindowOutcome.DropObviousRobocall),
                ),
                Case(
                    name = "three second required wait accepts two second silence then one more",
                    requiredSilenceMs = 3_000,
                    events =
                        listOf(
                            PostAnswerTimingEvent.Silence(2_000),
                            PostAnswerTimingEvent.Silence(1_000),
                        ),
                    expected = Either.Right(SilenceWindowOutcome.PlayGreeting),
                ),
                Case(
                    name = "required silence below one second is invalid",
                    requiredSilenceMs = 999,
                    events = listOf(PostAnswerTimingEvent.Silence(1_000)),
                    expected =
                        Either.Left(
                            CallFilterError.InvalidSilenceWindow("required silence 999 ms outside 1000..3000"),
                        ),
                ),
                Case(
                    name = "required silence above three seconds is invalid",
                    requiredSilenceMs = 3_001,
                    events = listOf(PostAnswerTimingEvent.Silence(1_000)),
                    expected =
                        Either.Left(
                            CallFilterError.InvalidSilenceWindow("required silence 3001 ms outside 1000..3000"),
                        ),
                ),
                Case(
                    name = "negative silence chunk is invalid",
                    requiredSilenceMs = 1_000,
                    events = listOf(PostAnswerTimingEvent.Silence(-1)),
                    expected =
                        Either.Left(
                            CallFilterError.InvalidSilenceWindow("silence duration -1 ms must be non-negative"),
                        ),
                ),
                Case(
                    name = "events end before required silence is invalid",
                    requiredSilenceMs = 2_000,
                    events = listOf(PostAnswerTimingEvent.Silence(500)),
                    expected =
                        Either.Left(
                            CallFilterError.InvalidSilenceWindow("insufficient silence 500ms for required 2000 ms"),
                        ),
                ),
                Case(
                    name = "robocall after wait completes plays greeting",
                    requiredSilenceMs = 1_000,
                    events =
                        listOf(
                            PostAnswerTimingEvent.Silence(1_000),
                            PostAnswerTimingEvent.RemoteSpeech(RemoteSpeechPattern.ObviousAutoDialer),
                        ),
                    expected = Either.Right(SilenceWindowOutcome.PlayGreeting),
                ),
            )
    }
}
