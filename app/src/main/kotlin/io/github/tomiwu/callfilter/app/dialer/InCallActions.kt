package io.github.tomiwu.callfilter.app.dialer

import android.telecom.VideoProfile
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallButton

/** Edge: runs one button press from the in-call screen or from a notification action. */
object InCallActions {
    /** Logs one line, `ui: <button>`, then acts on the current call. */
    fun press(button: CallButton) {
        logStep("ui", button.logName)
        val current = InCallHub.snapshot().current().fold({ null }, { tracked -> InCallHub.callOf(tracked.id) })
        when (button) {
            CallButton.Answer -> current?.answer(VideoProfile.STATE_AUDIO_ONLY)
            CallButton.Decline -> current?.reject(false, null)
            CallButton.HangUp -> current?.disconnect()
            CallButton.Mute -> InCallAudio.toggleMute()
            CallButton.Speaker -> InCallAudio.toggleSpeaker()
        }
    }
}
