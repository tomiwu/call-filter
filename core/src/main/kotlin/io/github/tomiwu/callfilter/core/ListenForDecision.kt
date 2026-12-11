package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.flatMap
import arrow.core.left
import arrow.core.right

/** Each answer of the caller has this listen budget. When it ends, the text so far counts as the final result. */
const val LISTEN_BUDGET_MS: Long = 10_000

/**
 * The end of the listen: [step] is the decision step, [assessment] the last classifier result,
 * [early] tells that the step came from partial results, and [atMs] is the time of the result that decided.
 */
data class Heard(
    val step: DecisionStep,
    val assessment: CallerAssessment,
    val early: Boolean,
    val atMs: Long,
)

/**
 * The streaming decision loop (ADR 0008). It reads the events of [ScreeningPorts.stt] and classifies each text.
 * A partial result can decide early ([earlyDecision]). A final result decides by [decideAssessment].
 * The step AskAgain plays the "ask again" clip once, drops the heard text, listens again and classifies the
 * joined text of both answers. A missing clip gives no ask: the call is unclear at once.
 * The caller stops the speech-to-text. The first error wins. The loop is iterative.
 */
fun listenForDecision(
    ports: ScreeningPorts,
    unclearSetting: UnclearSetting,
): Either<CallFilterError, Heard> =
    ports.stt.start().flatMap {
        listenLoop(ports, unclearSetting, Listen(ports.clock.nowMs(), "", emptyList(), asked = false))
    }

private tailrec fun listenLoop(
    ports: ScreeningPorts,
    unclearSetting: UnclearSetting,
    listen: Listen,
): Either<CallFilterError, Heard> =
    when (val next = listenStep(ports, unclearSetting, listen)) {
        is ListenStep.Done -> next.result
        is ListenStep.Continue -> listenLoop(ports, unclearSetting, next.listen)
    }

private fun listenStep(
    ports: ScreeningPorts,
    unclearSetting: UnclearSetting,
    listen: Listen,
): ListenStep =
    ports.stt.nextEvent().fold(
        { error -> ListenStep.Done(error.left()) },
        { event -> onEvent(ports, unclearSetting, listen, arrivalOf(ports.clock.nowMs(), listen, event)) },
    )

private fun onEvent(
    ports: ScreeningPorts,
    unclearSetting: UnclearSetting,
    listen: Listen,
    arrival: Arrival,
): ListenStep =
    ports.classifier.classify(arrival.text).fold(
        { error -> ListenStep.Done(error.left()) },
        { assessment ->
            if (arrival.ended) {
                endOfAnswer(ports, unclearSetting, listen, arrival, assessment)
            } else {
                earlyOrContinue(listen, arrival, assessment)
            }
        },
    )

private fun earlyOrContinue(
    listen: Listen,
    arrival: Arrival,
    assessment: CallerAssessment,
): ListenStep =
    (listen.history + assessment).let { history ->
        earlyDecision(history, sttTokens(arrival.text).size).fold(
            { ListenStep.Continue(listen.copy(history = history)) },
            { step -> ListenStep.Done(Heard(step, assessment, early = true, atMs = arrival.atMs).right()) },
        )
    }

private fun endOfAnswer(
    ports: ScreeningPorts,
    unclearSetting: UnclearSetting,
    listen: Listen,
    arrival: Arrival,
    assessment: CallerAssessment,
): ListenStep =
    when (val step = decideAssessment(assessment, listen.asked, unclearSetting)) {
        DecisionStep.AskAgain -> askOrGiveUp(ports, unclearSetting, arrival, assessment)
        else -> finish(step, assessment, arrival)
    }

/** The ask needs its clip. A missing clip gives no second question: the call is unclear at once. */
private fun askOrGiveUp(
    ports: ScreeningPorts,
    unclearSetting: UnclearSetting,
    arrival: Arrival,
    assessment: CallerAssessment,
): ListenStep =
    when (clipAction(ClipSlot.AskAgain, ports.askAgain.check().isRight())) {
        ClipAction.Play -> {
            askAndListenAgain(ports, arrival)
        }

        else -> {
            finish(
                decideAssessment(assessment, askedAlready = true, unclearSetting = unclearSetting),
                assessment,
                arrival,
            )
        }
    }

private fun finish(
    step: DecisionStep,
    assessment: CallerAssessment,
    arrival: Arrival,
): ListenStep = ListenStep.Done(Heard(step, assessment, early = false, atMs = arrival.atMs).right())

private fun askAndListenAgain(
    ports: ScreeningPorts,
    arrival: Arrival,
): ListenStep =
    playAskClip(ports.control, ports.askAgain)
        .flatMap { ports.stt.discardHeard() }
        .fold(
            { error -> ListenStep.Done(error.left()) },
            { ListenStep.Continue(Listen(ports.clock.nowMs(), arrival.text, emptyList(), asked = true)) },
        )
