package io.github.tomiwu.callfilter.screening

import android.content.Context
import android.telecom.Call
import android.telecom.CallAudioState
import java.util.concurrent.atomic.AtomicReference

/** What an in-call service needs from the engine. [ScreeningCoordinator] is the real one. */
interface ScreeningEngine {
    /** True when the engine takes the call. Then the host must not ring and must not open its call screen. */
    fun onCallAdded(call: Call): Boolean

    fun onCallRemoved(call: Call)

    fun onAudioStateChanged(state: CallAudioState)

    /** True while the engine waits for its decision on the call. */
    fun isScreening(call: Call): Boolean
}

/** The engine before the application installs it: it takes no call, so the host handles every call. */
private object NoScreeningEngine : ScreeningEngine {
    override fun onCallAdded(call: Call): Boolean = false

    override fun onCallRemoved(call: Call) = Unit

    override fun onAudioStateChanged(state: CallAudioState) = Unit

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
     * a call that passed, or a call that the engine handed over.
     */
    fun install(
        context: Context,
        config: ScreeningConfig,
        telecom: TelecomActions,
        openCall: (Call) -> Unit,
    ) = engine.set(
        ScreeningCoordinator(
            context,
            config,
            telecom,
            ScreeningListener { call, state, reason ->
                applyScreeningState(state, reason, DeviceCallNotices(context.applicationContext, call, openCall))
            },
        ),
    )

    override fun onCallAdded(call: Call): Boolean = engine.get().onCallAdded(call)

    override fun onCallRemoved(call: Call) = engine.get().onCallRemoved(call)

    override fun onAudioStateChanged(state: CallAudioState) = engine.get().onAudioStateChanged(state)

    override fun isScreening(call: Call): Boolean = engine.get().isScreening(call)
}
