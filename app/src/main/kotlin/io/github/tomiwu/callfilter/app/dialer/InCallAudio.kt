package io.github.tomiwu.callfilter.app.dialer

import android.telecom.CallAudioState
import android.telecom.InCallService
import io.github.tomiwu.callfilter.app.logStep
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicReference

/** Mute and speaker state as the user sees it. */
data class AudioToggles(
    val muted: Boolean,
    val speaker: Boolean,
)

/**
 * Edge: the mute and speaker state of the call audio, and the two toggles.
 * Each change from Telecom writes one log line: `audio: muted=<bool> route=<name>`.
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
        logStep("audio", "muted=${state.isMuted} route=${audioRouteName(state.route)}")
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

private val AUDIO_ROUTE_NAMES: Map<Int, String> =
    mapOf(
        CallAudioState.ROUTE_EARPIECE to "EARPIECE",
        CallAudioState.ROUTE_BLUETOOTH to "BLUETOOTH",
        CallAudioState.ROUTE_WIRED_HEADSET to "WIRED_HEADSET",
        CallAudioState.ROUTE_SPEAKER to "SPEAKER",
    )

private fun audioRouteName(route: Int): String = AUDIO_ROUTE_NAMES[route] ?: "OTHER($route)"
