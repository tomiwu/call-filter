package io.github.tomiwu.callfilter.screening

import io.github.tomiwu.callfilter.app.logStep

/** What the host shows or does for one call. The device gives the real one. A fake takes its place in a unit test. */
internal interface CallNotices {
    /** The quiet "Screening a call" notice. */
    fun showScreening()

    fun clearScreening()

    /** A short line: who was dropped and why. [reason] is a category label, never a recognised word. */
    fun showDropped(reason: String)

    /** Opens the in-call screen of the host for a call that stays up. */
    fun openCall()

    /** The call notification (full-screen intent, Answer, Decline) and the ringtone. [note] is the note text. */
    fun showRinging(note: String)

    /** Removes the call notification and stops the ringtone and the vibration. */
    fun clearRinging()
}

/** One step of the host for a [ScreeningState]. A state holds a list of them, so no `when` is needed. */
enum class HostEffect(
    private val step: (CallNotices, String) -> Unit,
) {
    SHOW_SCREENING({ notices, _ -> notices.showScreening() }),
    CLEAR_SCREENING({ notices, _ -> notices.clearScreening() }),
    SHOW_DROPPED({ notices, reason -> notices.showDropped(reason) }),
    OPEN_CALL({ notices, _ -> notices.openCall() }),
    SHOW_RINGING({ notices, note -> notices.showRinging(note) }),
    CLEAR_RINGING({ notices, _ -> notices.clearRinging() }),
    ;

    internal fun applyTo(
        notices: CallNotices,
        reason: String,
    ) = step(notices, reason)
}

/** Logs the state (no number, no words) and runs the steps of the state. */
internal fun applyScreeningState(
    state: ScreeningState,
    reason: String,
    notices: CallNotices,
) {
    logStep("screening-state", "${state.javaClass.simpleName} $reason")
    state.effects.forEach { effect -> effect.applyTo(notices, reason) }
}
