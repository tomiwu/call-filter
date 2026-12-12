package io.github.tomiwu.callfilter.screening

import android.content.Context
import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import arrow.core.getOrElse
import java.util.concurrent.atomic.AtomicReference

/** What an in-call service needs from the engine. [ScreeningCoordinator] is the real one. */
interface ScreeningEngine {
    /**
     * True when the engine takes the call with no ring. Then the host must not ring and must not open its call screen.
     * False: the host handles the call as normal. An unknown caller rings first when a ring delay is set.
     */
    fun onCallAdded(call: Call): Boolean

    fun onCallRemoved(call: Call)

    fun onAudioStateChanged(state: CallAudioState)

    /** The user tapped Answer on a call. The engine then does not answer it after the ring delay. */
    fun onAnswerRequested(call: Call)

    /** True while the engine screens the call with no ring, and the host must show nothing for it. */
    fun isScreening(call: Call): Boolean
}

/** The engine before the application installs it: it takes no call, so the host handles every call. */
private object NoScreeningEngine : ScreeningEngine {
    override fun onCallAdded(call: Call): Boolean = false

    override fun onCallRemoved(call: Call) = Unit

    override fun onAudioStateChanged(state: CallAudioState) = Unit

    override fun onAnswerRequested(call: Call) = Unit

    override fun isScreening(call: Call): Boolean = false
}

/**
 * Edge: the one engine of the process. The application installs it once in `onCreate`.
 * The in-call service of the host forwards the Telecom events here.
 * The host app supplies the Telecom commands and the way to open its call screen.
 */
object ScreeningHost : ScreeningEngine {
    private val engine = AtomicReference<ScreeningEngine>(NoScreeningEngine)

    /**
     * Builds the engine. [openCall] shows the in-call screen of the host for a call that stays up:
     * a call that passed, or a call that the engine handed over. [callScreen] is the intent that opens that screen:
     * the full-screen intent of the ring notification uses it.
     */
    fun install(
        context: Context,
        config: ScreeningConfig,
        telecom: TelecomActions,
        callScreen: (Context) -> Intent,
        openCall: (Call) -> Unit,
    ) = engine.set(
        ScreeningCoordinator(
            context,
            config,
            telecom,
            ScreeningListener { call, state, reason ->
                applyScreeningState(
                    state,
                    reason,
                    DeviceCallNotices(context.applicationContext, call, openCall, callScreen(context)),
                )
            },
        ),
    )

    override fun onCallAdded(call: Call): Boolean = engine.get().onCallAdded(call)

    override fun onCallRemoved(call: Call) = engine.get().onCallRemoved(call)

    override fun onAudioStateChanged(state: CallAudioState) = engine.get().onAudioStateChanged(state)

    override fun onAnswerRequested(call: Call) = engine.get().onAnswerRequested(call)

    override fun isScreening(call: Call): Boolean = engine.get().isScreening(call)

    /** True while a passed call rings for the owner. The in-call screen then shows the incoming layout. */
    fun passRinging(): Boolean = PassRegistry.ringDetail().isSome()

    /** The note lines (category, who, about, parcel, call back) of the call that rings now. Empty when none. */
    fun passRingDetail(): List<String> = PassRegistry.ringDetail().getOrElse { emptyList() }

    /** The Answer button. True when a passed call rings: the state machine takes the event, not Telecom. */
    fun answerPassed(): Boolean = PassRegistry.answerRinging()

    /** The Decline button. True when a passed call rings: the state machine takes the event, not Telecom. */
    fun declinePassed(): Boolean = PassRegistry.declineRinging()
}
