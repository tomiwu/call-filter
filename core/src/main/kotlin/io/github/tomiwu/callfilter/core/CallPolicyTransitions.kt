package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.none
import arrow.core.right
import arrow.core.some

internal fun contactRingStep(event: CallPolicyEvent): Either<CallFilterError, CallPolicyStepResult> =
    event.let { CallPolicyStepResult(CallPolicyState.ContactRing, none()).right() }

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
    silenceWindowAfterEvents(state.requiredSilenceMs, state.timingEvents + timingEvent).map { progress ->
        silenceProgressToResult(state.requiredSilenceMs, state.timingEvents + timingEvent, progress)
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
