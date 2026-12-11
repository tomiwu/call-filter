package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.none
import arrow.core.right
import arrow.core.some
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

class CallPolicyOrchestratorTest {
    private val unknownNumber = PhoneNumber("+48111000003")

    @Test
    fun `contact start rings and never screens on later events`() {
        assertEquals(contactStart(), callPolicyStart(CallerKind.Contact, requiredSilenceMs = 2_000))
        listOf(
            CallPolicyEvent.Silence(PostAnswerTimingEvent.Silence(500)),
            CallPolicyEvent.GreetingFinished,
        ).forEach { event ->
            assertEquals(
                Either.Right(CallPolicyStepResult(CallPolicyState.ContactRing, none())),
                callPolicyStep(CallPolicyState.ContactRing, event),
            )
        }
    }

    @Test
    fun `unknown silence path answers waits then plays greeting`() {
        val silenceState = CallPolicyState.UnknownSilence(1_500, timingEvents = emptyList())
        assertEquals(unknownStart(silenceState), callPolicyStart(CallerKind.Unknown(unknownNumber), 1_500))
        assertEquals(
            waitingAfterPartialSilence(),
            callPolicyStep(silenceState, CallPolicyEvent.Silence(PostAnswerTimingEvent.Silence(800))),
        )
        assertEquals(
            greetingReady(),
            callPolicyStep(
                CallPolicyState.UnknownSilence(1_500, listOf(PostAnswerTimingEvent.Silence(800))),
                CallPolicyEvent.Silence(PostAnswerTimingEvent.Silence(700)),
            ),
        )
    }

    @Test
    fun `unknown robocall during silence drops without greeting`() {
        val silenceState = CallPolicyState.UnknownSilence(2_000, timingEvents = emptyList())
        assertEquals(unknownStart(silenceState), callPolicyStart(CallerKind.Unknown(unknownNumber), 2_000))
        assertEquals(
            robocallDrop(),
            callPolicyStep(
                silenceState,
                CallPolicyEvent.Silence(
                    PostAnswerTimingEvent.RemoteSpeech(RemoteSpeechPattern.ObviousAutoDialer),
                ),
            ),
        )
    }

    @Test
    fun `unknown listens after the greeting`() {
        assertEquals(listenAfterGreeting(), afterGreeting(listOf(PostAnswerTimingEvent.Silence(2_000))))
    }

    @ParameterizedTest
    @MethodSource("startSilenceErrors")
    fun `unknown start rejects invalid silence budget`(case: StartSilenceErrorCase) {
        assertEquals(case.expected, callPolicyStart(CallerKind.Unknown(unknownNumber), case.requiredSilenceMs))
    }

    @ParameterizedTest
    @MethodSource("orchestratorStepCases")
    fun `call policy steps match overview branches`(case: OrchestratorCase) {
        assertEquals(case.expected, callPolicyStep(case.state, case.event), case.name)
    }

    private fun afterGreeting(timing: List<PostAnswerTimingEvent>): Either<CallFilterError, CallPolicyStepResult> =
        silenceStateAfter(timing).fold(
            { error -> error.left() },
            { state -> callPolicyStep(state, CallPolicyEvent.GreetingFinished) },
        )

    private fun silenceStateAfter(events: List<PostAnswerTimingEvent>): Either<CallFilterError, CallPolicyState> =
        walkSilenceEvents(events, CallPolicyState.UnknownSilence(2_000, timingEvents = emptyList()))

    private fun walkSilenceEvents(
        rest: List<PostAnswerTimingEvent>,
        state: CallPolicyState,
    ): Either<CallFilterError, CallPolicyState> =
        when {
            rest.isEmpty() -> {
                state.right()
            }

            else -> {
                callPolicyStep(state, CallPolicyEvent.Silence(rest.first())).fold(
                    { error -> error.left() },
                    { step -> walkSilenceEvents(rest.drop(1), step.state) },
                )
            }
        }

    data class StartSilenceErrorCase(
        val requiredSilenceMs: Long,
        val expected: Either<CallFilterError, CallPolicyStepResult>,
    )

    data class OrchestratorCase(
        val name: String,
        val state: CallPolicyState,
        val event: CallPolicyEvent,
        val expected: Either<CallFilterError, CallPolicyStepResult>,
    )

    companion object {
        private fun contactStart() =
            Either.Right(CallPolicyStepResult(CallPolicyState.ContactRing, CallAction.Ring.some()))

        private fun unknownStart(state: CallPolicyState) =
            Either.Right(CallPolicyStepResult(state, CallAction.Answer.some()))

        private fun waitingAfterPartialSilence() =
            Either.Right(
                CallPolicyStepResult(
                    CallPolicyState.UnknownSilence(1_500, listOf(PostAnswerTimingEvent.Silence(800))),
                    none(),
                ),
            )

        private fun greetingReady() =
            Either.Right(
                CallPolicyStepResult(CallPolicyState.AwaitingGreetingDone, CallAction.PlayGreeting.some()),
            )

        private fun robocallDrop() =
            Either.Right(
                CallPolicyStepResult(
                    CallPolicyState.Finished,
                    CallAction.Drop(SalesCategory.AutoDialer).some(),
                ),
            )

        private fun listenAfterGreeting() =
            Either.Right(
                CallPolicyStepResult(
                    CallPolicyState.Listening,
                    CallAction.Listen.some(),
                ),
            )

        @JvmStatic
        fun startSilenceErrors(): List<StartSilenceErrorCase> =
            listOf(
                StartSilenceErrorCase(
                    requiredSilenceMs = 999,
                    expected =
                        Either.Left(
                            CallFilterError.InvalidSilenceWindow(
                                "required silence 999 ms outside 1000..3000",
                            ),
                        ),
                ),
            )

        private val listeningIgnoresEvents =
            OrchestratorCase(
                name = "listening ignores events: the streaming loop decides",
                state = CallPolicyState.Listening,
                event = CallPolicyEvent.GreetingFinished,
                expected = Either.Right(CallPolicyStepResult(CallPolicyState.Listening, none())),
            )

        private val finishedIgnoresEvents =
            OrchestratorCase(
                name = "finished ignores further events",
                state = CallPolicyState.Finished,
                event = CallPolicyEvent.GreetingFinished,
                expected = Either.Right(CallPolicyStepResult(CallPolicyState.Finished, none())),
            )

        private val invalidPolicyEventCases =
            listOf(
                OrchestratorCase(
                    name = "greeting state rejects silence events",
                    state = CallPolicyState.AwaitingGreetingDone,
                    event = CallPolicyEvent.Silence(PostAnswerTimingEvent.Silence(500)),
                    expected =
                        Either.Left(
                            CallFilterError.InvalidCallPolicy(
                                "silence event not expected while greeting plays",
                            ),
                        ),
                ),
                OrchestratorCase(
                    name = "silence window rejects classifier events",
                    state = CallPolicyState.UnknownSilence(2_000, timingEvents = emptyList()),
                    event = CallPolicyEvent.GreetingFinished,
                    expected =
                        Either.Left(
                            CallFilterError.InvalidCallPolicy(
                                "post-answer timing event expected during silence window",
                            ),
                        ),
                ),
            )

        @JvmStatic
        fun orchestratorStepCases(): List<OrchestratorCase> =
            listOf(listeningIgnoresEvents, finishedIgnoresEvents) + invalidPolicyEventCases
    }
}
