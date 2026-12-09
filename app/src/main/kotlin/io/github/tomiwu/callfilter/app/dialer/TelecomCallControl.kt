package io.github.tomiwu.callfilter.app.dialer

import android.media.AudioManager
import android.os.SystemClock
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.VideoProfile
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.app.logWarn
import io.github.tomiwu.callfilter.core.CallControlPort

/**
 * Edge: answers, routes and ends one call through Telecom.
 * A third-party app cannot put audio into the cellular uplink. The greeting plays on the speaker
 * and the microphone picks it up. So the call must use the speaker route at full call volume.
 */
@Suppress("DEPRECATION")
class TelecomCallControl(
    private val service: InCallService,
    private val call: Call,
    private val audio: AudioManager,
) : CallControlPort {
    private var volumeBefore: Int? = null

    override fun answerAudioOnly() {
        logStep("answer", "requested, state ${callStateName(call.state)}")
        call.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    override fun routeToSpeaker() {
        val active = waitUntil(ACTIVE_WAIT_MS) { call.state == Call.STATE_ACTIVE }
        raiseCallVolume()
        val confirmed =
            (1..ROUTE_TRIES).any {
                service.setAudioRoute(CallAudioState.ROUTE_SPEAKER)
                waitUntil(ROUTE_WAIT_MS) { service.callAudioState?.route == CallAudioState.ROUTE_SPEAKER }
            }
        val route = service.callAudioState?.route
        val detail = "active=$active confirmed=$confirmed route=$route volume=${audio.getStreamVolume(
            AudioManager.STREAM_VOICE_CALL,
        )}/${audio.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)} mode=${audio.mode}"
        if (confirmed) logStep("route-speaker", detail) else logWarn("route-speaker", "NOT confirmed, $detail")
    }

    override fun noteRoute(stage: String) {
        logStep(
            "route",
            "$stage route=${service.callAudioState?.route} state=${callStateName(call.state)} mode=${audio.mode}",
        )
    }

    override fun callConnected(): Boolean = call.state == Call.STATE_ACTIVE

    override fun callLive(): Boolean = call.state != Call.STATE_DISCONNECTED && call.state != Call.STATE_DISCONNECTING

    override fun hangUp() {
        logStep("hang-up", "disconnect requested")
        call.disconnect()
    }

    override fun abortScreening() {
        logWarn("abort", "screening failed: mute the microphone, then disconnect")
        service.setMuted(true)
        call.disconnect()
    }

    override fun handOverToOwner() {
        logWarn("hand-over", "microphone failed after the answer: unmute and keep the call for the owner")
        service.setMuted(false)
    }

    /** Puts the call volume and the microphone back after the call ends. */
    fun restore() {
        volumeBefore?.let { before -> audio.setStreamVolume(AudioManager.STREAM_VOICE_CALL, before, 0) }
        volumeBefore = null
        service.setMuted(false)
        logStep("restore", "call volume and microphone mute reset")
    }

    private fun raiseCallVolume() {
        volumeBefore = volumeBefore ?: audio.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
        audio.setStreamVolume(
            AudioManager.STREAM_VOICE_CALL,
            audio.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL),
            0,
        )
    }

    private companion object {
        const val ACTIVE_WAIT_MS = 4_000L
        const val ROUTE_WAIT_MS = 1_500L
        const val ROUTE_TRIES = 2
    }
}

private const val POLL_MS = 50L

private fun waitUntil(
    limitMs: Long,
    condition: () -> Boolean,
): Boolean = pollUntil(SystemClock.elapsedRealtime() + limitMs, condition)

private tailrec fun pollUntil(
    deadlineMs: Long,
    condition: () -> Boolean,
): Boolean =
    when {
        condition() -> {
            true
        }

        SystemClock.elapsedRealtime() >= deadlineMs -> {
            false
        }

        else -> {
            Thread.sleep(POLL_MS)
            pollUntil(deadlineMs, condition)
        }
    }

private val CALL_STATE_NAMES: Map<Int, String> =
    mapOf(
        Call.STATE_NEW to "NEW",
        Call.STATE_RINGING to "RINGING",
        Call.STATE_DIALING to "DIALING",
        Call.STATE_ACTIVE to "ACTIVE",
        Call.STATE_HOLDING to "HOLDING",
        Call.STATE_DISCONNECTED to "DISCONNECTED",
        Call.STATE_CONNECTING to "CONNECTING",
        Call.STATE_DISCONNECTING to "DISCONNECTING",
    )

fun callStateName(state: Int): String = CALL_STATE_NAMES[state] ?: "OTHER($state)"
