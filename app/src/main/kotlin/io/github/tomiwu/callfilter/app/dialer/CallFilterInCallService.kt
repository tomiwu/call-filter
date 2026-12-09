package io.github.tomiwu.callfilter.app.dialer

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import arrow.core.Either
import arrow.core.flatMap
import io.github.tomiwu.callfilter.app.CallFilterApplication
import io.github.tomiwu.callfilter.app.InCallActivity
import io.github.tomiwu.callfilter.app.audio.MicrophoneReady
import io.github.tomiwu.callfilter.app.audio.SharedMicrophone
import io.github.tomiwu.callfilter.app.audio.SpeakerGreetingPlayer
import io.github.tomiwu.callfilter.app.contacts.ContactNameLookup
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.app.logWarn
import io.github.tomiwu.callfilter.core.CallDecision
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.DEFAULT_REQUIRED_SILENCE_MS
import io.github.tomiwu.callfilter.core.ElapsedClockPort
import io.github.tomiwu.callfilter.core.GreetingPlayerPort
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.PostAnswerTimingPort
import io.github.tomiwu.callfilter.core.RingDecision
import io.github.tomiwu.callfilter.core.ScreeningPorts
import io.github.tomiwu.callfilter.core.catching
import io.github.tomiwu.callfilter.core.ringDecision
import io.github.tomiwu.callfilter.core.screenIncomingCall
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Edge: wires an incoming call to the screening flow.
 * The flow blocks on the microphone and the speaker, so it runs on one background thread.
 * Logs hold state names, counts and class names only: never a number, a transcript, or a token.
 */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
class CallFilterInCallService : InCallService() {
    private val screeningThread: ExecutorService = Executors.newSingleThreadExecutor()
    private val lookupThread: ExecutorService = Executors.newSingleThreadExecutor()
    private var control: TelecomCallControl? = null
    private var notifier: InCallNotifier? = null
    private var ringer: IncomingRinger? = null
    private val onHubChange: () -> Unit = { notifier?.update(InCallHub.snapshot().current()) }

    private val stateLogger =
        object : Call.Callback() {
            override fun onStateChanged(
                call: Call,
                state: Int,
            ) {
                logStep("call-state", callStateName(state))
                if (state != Call.STATE_RINGING) ringer?.stop(call)
                InCallHub.refresh(call)
            }
        }

    override fun onCreate() {
        super.onCreate()
        notifier = InCallNotifier(this)
        ringer = IncomingRinger(this)
        InCallAudio.attach(this)
        InCallHub.changes.subscribe(onHubChange)
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        InCallAudio.onAudioState(audioState)
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        val incoming = call.details?.callDirection == Call.Details.DIRECTION_INCOMING
        logStep("call-added", "incoming=$incoming")
        call.registerCallback(stateLogger)
        trackForScreen(call)
        if (incoming) {
            startScreening(call)
        } else {
            openInCallScreen()
        }
    }

    /** An outgoing call is never screened. Nothing rings, so the service opens the in-call screen itself. */
    private fun openInCallScreen() {
        catching("open in-call screen") {
            startActivity(Intent(this, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onLeft { logWarn("in-call", "screen not opened for an outgoing call") }
    }

    /** Puts the call in the registry at once. The contact name follows from a background lookup. */
    private fun trackForScreen(call: Call) {
        val number =
            call.details
                ?.handle
                ?.schemeSpecificPart
                .orEmpty()
        val id = InCallHub.add(call, number)
        val lookup = ContactNameLookup(applicationContext)
        lookupThread.execute { InCallHub.setName(id, lookup.displayName(number)) }
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(stateLogger)
        ringer?.stop(call)
        InCallHub.remove(call)
        logStep("call-removed", "calls left=${calls.size}")
        if (calls.isEmpty()) {
            control?.restore()
            control = null
        }
        super.onCallRemoved(call)
    }

    private fun startScreening(call: Call) {
        when (val parsed = dialHandleToPhoneNumber(call.details?.handle?.schemeSpecificPart)) {
            is Either.Left -> {
                logWarn("screening", "ignored: invalid dial handle, the call keeps ringing")
                ringer?.ring(call, RingDecision.Ring)
            }

            is Either.Right -> {
                screeningThread.execute { screen(parsed.value, call) }
            }
        }
    }

    override fun onDestroy() {
        InCallHub.changes.unsubscribe(onHubChange)
        InCallAudio.detach(this)
        notifier?.clear()
        notifier = null
        ringer?.stopAll()
        ringer = null
        screeningThread.shutdown()
        lookupThread.shutdown()
        super.onDestroy()
    }

    private fun screen(
        number: PhoneNumber,
        call: Call,
    ) {
        val app = application as CallFilterApplication
        val greeting = app.newGreetingPlayer()
        ringer?.ring(call, ringDecision(number, app.contactsPort, greeting))
        val callControl = TelecomCallControl(this, call, getSystemService(Context.AUDIO_SERVICE) as AudioManager)
        control = callControl
        logStep("screening", "started")
        app.newMicrophone().use { microphone ->
            app.newPostAnswerTiming(microphone).use { timing ->
                val result =
                    untilCallEnds(telecomRegistrar(call), { stopOnCallEnd(greeting, microphone) }) {
                        catching("call screening") {
                            screenIncomingCall(
                                number,
                                app.contactsPort,
                                DEFAULT_REQUIRED_SILENCE_MS,
                                screeningPorts(app, callControl, greeting, microphone, timing),
                            )
                        }
                    }
                logResult(result.flatMap { inner -> inner })
            }
        }
    }

    private fun logResult(result: Either<CallFilterError, CallDecision>) {
        when (result) {
            is Either.Left -> logWarn("screening", "stopped: ${result.value.message}")
            is Either.Right -> logStep("screening", "decision ${result.value.javaClass.simpleName}")
        }
    }
}

private fun screeningPorts(
    app: CallFilterApplication,
    callControl: TelecomCallControl,
    greeting: GreetingPlayerPort,
    microphone: SharedMicrophone,
    timing: PostAnswerTimingPort,
) = ScreeningPorts(
    callControl,
    timing,
    greeting,
    MicrophoneReady(app, microphone),
    app.newSpeechToText(microphone),
    app.newTelegramNotifier(),
    ElapsedClockPort { SystemClock.elapsedRealtime() },
)

private fun stopOnCallEnd(
    greeting: SpeakerGreetingPlayer,
    microphone: SharedMicrophone,
) {
    logStep("screening", "call ended: stop the greeting and the microphone reads")
    greeting.cancel()
    microphone.cancel()
}
