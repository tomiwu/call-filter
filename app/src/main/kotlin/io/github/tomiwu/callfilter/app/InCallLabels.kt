package io.github.tomiwu.callfilter.app

import io.github.tomiwu.callfilter.R
import io.github.tomiwu.callfilter.core.CallButton
import io.github.tomiwu.callfilter.core.CallPhase

/** Edge: the text of the call state, for the in-call screen and the notification. */
fun stateLabel(phase: CallPhase): Int =
    when (phase) {
        CallPhase.Ringing -> R.string.in_call_state_ringing
        CallPhase.Ongoing -> R.string.in_call_state_ongoing
    }

/** Edge: the text of a notification action. Mute and Speaker are not notification actions. */
fun actionLabel(button: CallButton): Int =
    when (button) {
        CallButton.Answer -> R.string.action_answer
        CallButton.Decline -> R.string.action_decline
        CallButton.HangUp -> R.string.action_hang_up
        CallButton.Mute -> R.string.action_mute_off
        CallButton.Speaker -> R.string.action_speaker_off
    }
