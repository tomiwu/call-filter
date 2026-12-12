package io.github.tomiwu.callfilter.screening

import android.media.AudioManager
import android.os.SystemClock
import android.telecom.Call
import android.telecom.CallAudioState
import arrow.core.None
import arrow.core.Option
import arrow.core.Some
import arrow.core.getOrElse
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.app.logWarn
import io.github.tomiwu.callfilter.core.CallControlPort
import java.util.concurrent.atomic.AtomicInteger

/** Edge: the call volume of the voice stream. */
internal interface CallVolume {
    fun current(): Int

    fun max(): Int

    fun set(level: Int)

    fun mode(): Int
}

internal class AudioCallVolume(
    private val audio: AudioManager,
) : CallVolume {
    override fun current(): Int = audio.getStreamVolume(AudioManager.STREAM_VOICE_CALL)

    override fun max(): Int = audio.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)

    override fun set(level: Int) = audio.setStreamVolume(AudioManager.STREAM_VOICE_CALL, level, 0)

    override fun mode(): Int = audio.mode
}

/** Edge: waits until a condition is true or the limit passes. */
internal fun interface Waiter {
    fun until(
        limitMs: Long,
        condition: () -> Boolean,
    ): Boolean
}

private const val POLL_MS = 50L

/** Polls [condition] every [POLL_MS] with the given clock and sleep. A fake clock and a fake sleep make a test fast. */
internal class PollingWaiter(
    private val now: () -> Long,
    private val sleep: (Long) -> Unit,
) : Waiter {
    override fun until(
        limitMs: Long,
        condition: () -> Boolean,
    ): Boolean = pollUntil(now() + limitMs, now, sleep, condition)
}

private tailrec fun pollUntil(
    deadlineMs: Long,
    now: () -> Long,
    sleep: (Long) -> Unit,
    condition: () -> Boolean,
): Boolean =
    when {
        condition() -> {
            true
        }

        now() >= deadlineMs -> {
            false
        }

        else -> {
            sleep(POLL_MS)
            pollUntil(deadlineMs, now, sleep, condition)
        }
    }

internal fun deviceWaiter(): Waiter = PollingWaiter(SystemClock::elapsedRealtime, Thread::sleep)

/** The audio route that Telecom reported last. The coordinator writes it. The speaker check reads it. */
internal class RouteTracker {
    private val route = AtomicInteger(UNKNOWN)

    fun set(value: Int) = route.set(value)

    fun current(): Int = route.get()

    companion object {
        const val UNKNOWN = -1
    }
}

/** Runs [attempt] up to [times] times. It stops at the first true. */
internal tailrec fun tryUntil(
    times: Int,
    attempt: () -> Boolean,
): Boolean =
    when {
        times <= 0 -> false
        attempt() -> true
        else -> tryUntil(times - 1, attempt)
    }

/** Keeps the volume of the first raise, so a restore puts the first value back. */
private class VolumeSaver(
    private val volume: CallVolume,
) {
    private var before: Option<Int> = None

    fun raise() {
        before = if (before.isSome()) before else Some(volume.current())
        volume.set(volume.max())
    }

    fun restore() {
        before.onSome { level -> volume.set(level) }
        before = None
    }
}

/**
 * Keeps the audio route of the first speaker request. The owner gets this route back after a pass.
 * No route known before, or the speaker itself, gives the earpiece: the speaker must not stay on.
 */
private class RouteSaver(
    private val route: RouteTracker,
) {
    private var before: Option<Int> = None

    fun remember() {
        before = if (before.isSome()) before else Some(route.current())
    }

    fun target(): Int =
        before
            .filter { saved -> saved in RESTORABLE_ROUTES }
            .getOrElse { CallAudioState.ROUTE_EARPIECE }
            .also { before = None }

    private companion object {
        val RESTORABLE_ROUTES =
            setOf(
                CallAudioState.ROUTE_EARPIECE,
                CallAudioState.ROUTE_BLUETOOTH,
                CallAudioState.ROUTE_WIRED_HEADSET,
            )
    }
}

/** Edge: the answer and the state questions of one call. [TelecomCallControl] adds the audio. */
internal abstract class CallLifecycle(
    protected val call: ScreenedCall,
) : ScreenControl {
    override fun answerAudioOnly() {
        logStep("answer", "requested, state ${callStateName(call.state)}")
        call.answerAudioOnly()
    }

    override fun callConnected(): Boolean = call.state == Call.STATE_ACTIVE

    override fun callLive(): Boolean = !isEndedCallState(call.state)
}

/**
 * Edge: routes, mutes and ends one call through Telecom.
 * A third-party app cannot put audio into the cellular uplink. The greeting plays on the speaker
 * and the microphone picks it up. So the call must use the speaker route at full call volume.
 * After the greeting the uplink is muted ([muteUplink]): the live microphone next to the loudspeaker
 * would send the caller his own voice back. The app capture keeps reading while the uplink is muted.
 * A pass puts the route, the volume and the mute back ([releaseToOwner]). It asks for the route twice.
 * It unmutes only when the route is not the speaker: a live uplink on the speaker is the echo state.
 */
internal class TelecomCallControl(
    call: ScreenedCall,
    private val telecom: TelecomActions,
    private val route: RouteTracker,
    private val volume: CallVolume,
    private val waiter: Waiter,
) : CallLifecycle(call) {
    private val saved = VolumeSaver(volume)
    private val savedRoute = RouteSaver(route)

    @Volatile
    override var handedOver: Boolean = false
        private set

    override fun routeToSpeaker() {
        val active = waiter.until(ACTIVE_WAIT_MS) { call.state == Call.STATE_ACTIVE }
        saved.raise()
        savedRoute.remember()
        val confirmed = tryUntil(ROUTE_TRIES) { requestRoute(telecom, route, waiter, CallAudioState.ROUTE_SPEAKER) }
        val detail =
            "active=$active confirmed=$confirmed route=${route.current()} " +
                "volume=${volume.current()}/${volume.max()} mode=${volume.mode()}"
        if (confirmed) logStep("route-speaker", detail) else logWarn("route-speaker", "NOT confirmed, $detail")
    }

    override fun noteRoute(stage: String) {
        logStep("route", "$stage route=${route.current()} state=${callStateName(call.state)} mode=${volume.mode()}")
    }

    override fun muteUplink() {
        telecom.setMuted(true)
        logStep("uplink", "muted")
    }

    override fun unmuteUplink() {
        telecom.setMuted(false)
        logStep("uplink", "live for the ask clip")
    }

    override fun routeToEarpiece() {
        val confirmed = tryUntil(ROUTE_TRIES) { requestRoute(telecom, route, waiter, CallAudioState.ROUTE_EARPIECE) }
        saved.restore()
        logStep("uplink", "earpiece confirmed=$confirmed route=${audioRouteName(route.current())}")
    }

    override fun releaseToOwner() {
        val target = savedRoute.target()
        val confirmed = tryUntil(ROUTE_TRIES) { requestRoute(telecom, route, waiter, target) }
        saved.restore()
        if (route.current() == CallAudioState.ROUTE_SPEAKER) {
            logWarn("uplink", "release blocked route=SPEAKER")
        } else {
            telecom.setMuted(false)
            logStep("uplink", "released route=${audioRouteName(target)} confirmed=$confirmed")
        }
    }

    override fun hangUp() {
        telecom.setMuted(true)
        logStep("hang-up", "uplink muted, disconnect requested")
        call.disconnect()
    }

    override fun abortScreening() {
        logWarn("abort", "screening failed: mute the microphone, then disconnect")
        telecom.setMuted(true)
        call.disconnect()
    }

    override fun handOverToOwner() {
        logWarn("hand-over", "microphone failed after the answer: release the call to the owner")
        handedOver = true
        releaseToOwner()
    }

    /** Puts the call volume and the microphone back after the call ends. */
    override fun restore() {
        saved.restore()
        telecom.setMuted(false)
        logStep("restore", "call volume and microphone mute reset")
    }

    private companion object {
        const val ACTIVE_WAIT_MS = 4_000L
        const val ROUTE_TRIES = 2
    }
}

private const val ROUTE_WAIT_MS = 1_500L

/** Asks Telecom for [target] and waits for the confirmation. Gives true when the tracker shows [target]. */
private fun requestRoute(
    telecom: TelecomActions,
    route: RouteTracker,
    waiter: Waiter,
    target: Int,
): Boolean =
    telecom.setAudioRoute(target).let {
        waiter.until(ROUTE_WAIT_MS) { route.current() == target }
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

private val AUDIO_ROUTE_NAMES: Map<Int, String> =
    mapOf(
        CallAudioState.ROUTE_EARPIECE to "EARPIECE",
        CallAudioState.ROUTE_BLUETOOTH to "BLUETOOTH",
        CallAudioState.ROUTE_WIRED_HEADSET to "WIRED_HEADSET",
        CallAudioState.ROUTE_SPEAKER to "SPEAKER",
    )

internal fun audioRouteName(route: Int): String = AUDIO_ROUTE_NAMES[route] ?: "OTHER($route)"
