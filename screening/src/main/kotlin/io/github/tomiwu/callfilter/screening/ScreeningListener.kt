package io.github.tomiwu.callfilter.screening

import android.telecom.Call

/** Where a screened call stands. */
sealed interface ScreeningState {
    /** The engine took the call and runs the greeting and the classifier. */
    data object Screening : ScreeningState

    /** The classifier let the call through. The call stays connected for the owner. */
    data object Passed : ScreeningState

    /** The classifier ended the call as a sales call or an auto-dialer. */
    data object Dropped : ScreeningState
}

/** A state and its short English reason label. The label is empty while the call is in [ScreeningState.Screening]. */
data class ScreeningUpdate(
    val state: ScreeningState,
    val reason: String,
)

/**
 * The host listens here, for its screen and for its notes store.
 * Calls arrive on the screening thread, not on the main thread.
 * A screening that fails before a decision reports no final state: the host sees the call end instead.
 * [reason] holds a label such as "courier" or "finance". It never holds a number or a transcript.
 */
fun interface ScreeningListener {
    fun onScreening(
        call: Call,
        state: ScreeningState,
        reason: String,
    )
}

/**
 * What the host gives to the engine and cannot be read from the call:
 * the build mode, the Telegram values and the filter switch.
 */
class ScreeningConfig(
    val debugBuild: Boolean,
    val telegramBotToken: String,
    val telegramChatId: String,
    val filterEnabled: () -> Boolean = { true },
)

/** The Telecom commands that only the in-call service can run. The host service implements it. */
interface TelecomActions {
    fun setMuted(muted: Boolean)

    fun setAudioRoute(route: Int)
}
