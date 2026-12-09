package io.github.tomiwu.callfilter.app.dialer

import android.telecom.CallAudioState
import android.telecom.InCallService
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicReference

/** Mute and speaker state as the user sees it. */
data class AudioToggles(
    val muted: Boolean,
    val speaker: Boolean,
)

/**
 * Edge: the mute and speaker state of the call audio, and the two toggles.
 * The screening engine writes the log line `audio: muted=<bool> route=<name>` for each change.
 */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
object InCallAudio {
    private val toggles = AtomicReference(AudioToggles(muted = false, speaker = false))

    private val service = AtomicReference<WeakReference<InCallService>?>(null)

    fun state(): AudioToggles = toggles.get()

    fun attach(service: InCallService) {
        this.service.set(WeakReference(service))
    }

    fun detach(service: InCallService) {
        val current = this.service.get()
        if (current?.get() === service) this.service.compareAndSet(current, null)
    }

    fun onAudioState(state: CallAudioState) {
        toggles.set(AudioToggles(state.isMuted, state.route == CallAudioState.ROUTE_SPEAKER))
        InCallHub.changes.fire()
    }

    fun toggleMute() {
        service.get()?.get()?.setMuted(!toggles.get().muted)
    }

    fun toggleSpeaker() {
        val route = if (toggles.get().speaker) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER
        service.get()?.get()?.setAudioRoute(route)
    }
}
