package io.github.tomiwu.callfilter.core

import arrow.core.Option

/** One user action on a call. [logName] is the word in the log line `ui: <logName>`. */
enum class CallButton(
    val logName: String,
) {
    Answer("answer"),
    Decline("decline"),
    HangUp("hangup"),
    Mute("mute"),
    Speaker("speaker"),
}

/** Buttons on the in-call screen for [phase]. */
fun screenButtons(phase: CallPhase): List<CallButton> =
    when (phase) {
        CallPhase.Ringing -> listOf(CallButton.Answer, CallButton.Decline)
        CallPhase.Ongoing -> listOf(CallButton.HangUp, CallButton.Mute, CallButton.Speaker)
    }

/** Actions on the call notification for [phase]. */
fun notificationButtons(phase: CallPhase): List<CallButton> =
    when (phase) {
        CallPhase.Ringing -> listOf(CallButton.Answer, CallButton.Decline)
        CallPhase.Ongoing -> listOf(CallButton.HangUp)
    }

/** Only a ringing call must open the in-call screen on its own, even over the lock screen. */
fun usesFullScreenIntent(phase: CallPhase): Boolean = phase == CallPhase.Ringing

/** The button for a log name, or None for an unknown name. */
fun callButtonOf(logName: String): Option<CallButton> =
    Option.fromNullable(CallButton.entries.firstOrNull { button -> button.logName == logName })
