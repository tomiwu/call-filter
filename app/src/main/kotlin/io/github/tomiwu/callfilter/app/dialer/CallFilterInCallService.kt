package io.github.tomiwu.callfilter.app.dialer

import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import io.github.tomiwu.callfilter.BuildConfig
import io.github.tomiwu.callfilter.app.InCallActivity
import io.github.tomiwu.callfilter.app.contacts.ContactNameLookup
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.app.logWarn
import io.github.tomiwu.callfilter.core.RingDecision
import io.github.tomiwu.callfilter.core.catching
import io.github.tomiwu.callfilter.screening.ScreeningConfig
import io.github.tomiwu.callfilter.screening.ScreeningCoordinator
import io.github.tomiwu.callfilter.screening.ScreeningListener
import io.github.tomiwu.callfilter.screening.TelecomActions
import io.github.tomiwu.callfilter.screening.callStateName
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Edge: the host of the screening engine. It forwards the Telecom events to [ScreeningCoordinator]
 * and handles every call that the engine does not take: a contact or an unknown caller with no greeting rings,
 * and an outgoing call opens the in-call screen.
 * Logs hold state names, counts and class names only: never a number, a transcript, or a token.
 */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
class CallFilterInCallService : InCallService() {
    private val lookupThread: ExecutorService = Executors.newSingleThreadExecutor()
    private var coordinator: ScreeningCoordinator? = null
    private var notifier: InCallNotifier? = null
    private var ringer: IncomingRinger? = null
    private val onHubChange: () -> Unit = { notifier?.update(InCallHub.snapshot().current()) }

    private val telecomActions =
        object : TelecomActions {
            override fun setMuted(muted: Boolean) = this@CallFilterInCallService.setMuted(muted)

            override fun setAudioRoute(route: Int) = this@CallFilterInCallService.setAudioRoute(route)
        }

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
        coordinator =
            ScreeningCoordinator(
                applicationContext,
                ScreeningConfig(BuildConfig.DEBUG, BuildConfig.TELEGRAM_BOT_TOKEN, BuildConfig.TELEGRAM_CHAT_ID),
                telecomActions,
                ScreeningListener { _, state, reason ->
                    logStep("screening-state", "${state.javaClass.simpleName} $reason")
                },
            )
        InCallAudio.attach(this)
        InCallHub.changes.subscribe(onHubChange)
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        coordinator?.onAudioStateChanged(audioState)
        InCallAudio.onAudioState(audioState)
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        val incoming = call.details?.callDirection == Call.Details.DIRECTION_INCOMING
        logStep("call-added", "incoming=$incoming")
        call.registerCallback(stateLogger)
        trackForScreen(call)
        val taken = coordinator?.onCallAdded(call) == true
        when {
            taken -> Unit
            incoming -> ringer?.ring(call, RingDecision.Ring)
            else -> openInCallScreen()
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
        coordinator?.onCallRemoved(call)
        super.onCallRemoved(call)
    }

    override fun onDestroy() {
        InCallHub.changes.unsubscribe(onHubChange)
        InCallAudio.detach(this)
        notifier?.clear()
        notifier = null
        ringer?.stopAll()
        ringer = null
        coordinator?.close()
        coordinator = null
        lookupThread.shutdown()
        super.onDestroy()
    }
}
