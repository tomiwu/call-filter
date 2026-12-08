package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.none
import arrow.core.right
import arrow.core.some

internal fun greetingDoneStep(event: CallPolicyEvent): Either<CallFilterError, CallPolicyStepResult> =
    when (event) {
        CallPolicyEvent.GreetingFinished -> {
            CallPolicyStepResult(
                CallPolicyState.Classifying(OfflineClassifierState.Listening),
                CallAction.Listen.some(),
            ).right()
        }

        else -> {
            invalidPolicyEvent("silence event not expected while greeting plays")
        }
    }

internal fun unknownSilenceStep(
    state: CallPolicyState.UnknownSilence,
    event: CallPolicyEvent,
): Either<CallFilterError, CallPolicyStepResult> =
    when (event) {
        is CallPolicyEvent.Silence -> afterSilenceTimingEvent(state, event.event)
        else -> invalidPolicyEvent("post-answer timing event expected during silence window")
    }

internal fun classifyingStep(
    state: CallPolicyState.Classifying,
    event: CallPolicyEvent,
): Either<CallFilterError, CallPolicyStepResult> =
    when (event) {
        is CallPolicyEvent.Classifier -> {
            offlineClassifierStep(state.classifier, event.event).map { nextClassifier ->
                classifierToPolicyResult(nextClassifier)
            }
        }

        else -> {
            invalidPolicyEvent("classifier event expected while listening")
        }
    }

private fun afterSilenceTimingEvent(
    state: CallPolicyState.UnknownSilence,
    timingEvent: PostAnswerTimingEvent,
): Either<CallFilterError, CallPolicyStepResult> =
    (state.timingEvents + timingEvent).let { events ->
        silenceWindowAfterEvents(state.requiredSilenceMs, events).map { progress ->
            silenceProgressToResult(state.requiredSilenceMs, compactSilenceEvents(events), progress)
        }
    }

/**
 * Keeps the waiting state small: a speech reset drops all earlier events,
 * and the silence chunks since the last reset become one chunk.
 * The window result is the same, and the state does not grow with the number of reads.
 */
private fun compactSilenceEvents(events: List<PostAnswerTimingEvent>): List<PostAnswerTimingEvent> =
    events
        .takeLastWhile { it is PostAnswerTimingEvent.Silence }
        .filterIsInstance<PostAnswerTimingEvent.Silence>()
        .let { chunks ->
            when {
                chunks.isEmpty() -> emptyList()
                else -> listOf(PostAnswerTimingEvent.Silence(chunks.sumOf { it.durationMs }))
            }
        }

private fun silenceProgressToResult(
    requiredSilenceMs: Long,
    events: List<PostAnswerTimingEvent>,
    progress: SilenceWindowProgress,
): CallPolicyStepResult =
    when (progress) {
        SilenceWindowProgress.Waiting -> {
            CallPolicyStepResult(CallPolicyState.UnknownSilence(requiredSilenceMs, events), none())
        }

        is SilenceWindowProgress.Resolved -> {
            outcomeToPolicyResult(progress.outcome)
        }
    }

private fun outcomeToPolicyResult(outcome: SilenceWindowOutcome): CallPolicyStepResult =
    when (outcome) {
        SilenceWindowOutcome.PlayGreeting -> {
            CallPolicyStepResult(CallPolicyState.AwaitingGreetingDone, CallAction.PlayGreeting.some())
        }

        SilenceWindowOutcome.DropObviousRobocall -> {
            CallPolicyStepResult(
                CallPolicyState.Finished,
                CallAction.Drop(SalesCategory.AutoDialer).some(),
            )
        }
    }

private fun classifierToPolicyResult(classifier: OfflineClassifierState): CallPolicyStepResult =
    when (classifier) {
        OfflineClassifierState.Listening -> {
            CallPolicyStepResult(CallPolicyState.Classifying(classifier), none())
        }

        is OfflineClassifierState.Decided -> {
            decidedClassifierResult(classifier)
        }
    }

private fun decidedClassifierResult(classifier: OfflineClassifierState.Decided): CallPolicyStepResult =
    classifier.decision.let { decision ->
        val action =
            if (decision is CallDecision.Drop) {
                CallAction.Drop(decision.category)
            } else {
                CallAction.Pass((decision as CallDecision.Pass).reason)
            }
        CallPolicyStepResult(CallPolicyState.Finished, action.some())
    }

private fun invalidPolicyEvent(reason: String): Either<CallFilterError, CallPolicyStepResult> =
    CallFilterError.InvalidCallPolicy(reason).left()
