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
            marketingClassifierEvent(),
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

    @ParameterizedTest
    @MethodSource("classifierOutcomes")
    fun `unknown classifies after greeting`(case: ClassifierOutcomeCase) {
        assertEquals(listenAfterGreeting(), afterGreeting(case.timing))
        assertEquals(
            case.expected,
            callPolicyStep(listening(), CallPolicyEvent.Classifier(case.event)),
        )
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

    data class ClassifierOutcomeCase(
        val timing: List<PostAnswerTimingEvent>,
        val event: OfflineClassifierEvent,
        val expected: Either<CallFilterError, CallPolicyStepResult>,
    )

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
                    CallPolicyState.Classifying(OfflineClassifierState.Listening),
                    CallAction.Listen.some(),
                ),
            )

        private fun listening() = CallPolicyState.Classifying(OfflineClassifierState.Listening)

        private fun marketingClassifierEvent() =
            CallPolicyEvent.Classifier(
                OfflineClassifierEvent.TranscriptHeard("marketing offer today only", listenedMs = 5_000),
            )

        private val courierOutcome =
            ClassifierOutcomeCase(
                timing = listOf(PostAnswerTimingEvent.Silence(2_000)),
                event =
                    OfflineClassifierEvent.TranscriptHeard(
                        "dzien dobry kurier z paczką testową",
                        listenedMs = 1_000,
                    ),
                expected =
                    Either.Right(
                        CallPolicyStepResult(
                            CallPolicyState.Finished,
                            CallAction.Pass(PassReason.Courier).some(),
                        ),
                    ),
            )

        private val financeDropOutcome =
            ClassifierOutcomeCase(
                timing = listOf(PostAnswerTimingEvent.Silence(2_000)),
                event =
                    OfflineClassifierEvent.TranscriptHeard(
                        "dzień dobry oferta kredytu testowego",
                        listenedMs = 1_000,
                    ),
                expected =
                    Either.Right(
                        CallPolicyStepResult(
                            CallPolicyState.Finished,
                            CallAction.Drop(SalesCategory.Finance).some(),
                        ),
                    ),
            )

        @JvmStatic
        fun classifierOutcomes(): List<ClassifierOutcomeCase> = listOf(courierOutcome, financeDropOutcome)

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

        private val classifierStillListening =
            OrchestratorCase(
                name = "classifier keeps listening without action",
                state = CallPolicyState.Classifying(OfflineClassifierState.Listening),
                event =
                    CallPolicyEvent.Classifier(
                        OfflineClassifierEvent.TranscriptHeard(
                            "witam dzwonię w sprawie",
                            listenedMs = 1_000,
                        ),
                    ),
                expected =
                    Either.Right(
                        CallPolicyStepResult(
                            CallPolicyState.Classifying(OfflineClassifierState.Listening),
                            none(),
                        ),
                    ),
            )

        private val finishedIgnoresClassifier =
            OrchestratorCase(
                name = "finished ignores further classifier events",
                state = CallPolicyState.Finished,
                event =
                    CallPolicyEvent.Classifier(
                        OfflineClassifierEvent.TranscriptHeard("courier", listenedMs = 1),
                    ),
                expected =
                    Either.Right(
                        CallPolicyStepResult(CallPolicyState.Finished, none()),
                    ),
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
                OrchestratorCase(
                    name = "classifying rejects silence events",
                    state = CallPolicyState.Classifying(OfflineClassifierState.Listening),
                    event = CallPolicyEvent.Silence(PostAnswerTimingEvent.Silence(500)),
                    expected =
                        Either.Left(
                            CallFilterError.InvalidCallPolicy(
                                "classifier event expected while listening",
                            ),
                        ),
                ),
            )

        @JvmStatic
        fun orchestratorStepCases(): List<OrchestratorCase> =
            listOf(classifierStillListening, finishedIgnoresClassifier) + invalidPolicyEventCases
    }
}
