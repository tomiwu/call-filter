package io.github.tomiwu.callfilter.screening

import android.telecom.Call

/**
 * Where a screened call stands. Each state names what the host does for it (see [HostEffect]).
 * A taken call ends in one of Passed, Dropped, HandedOver or Ended.
 * After Passed the phone rings for the owner: RingingForOwner, then RingEnded, and Answered when the owner answers.
 */
sealed interface ScreeningState {
    /** The steps that the host runs for this state, in order. */
    val effects: List<HostEffect>

    /** The engine took the call and runs the greeting and the classifier. */
    data object Screening : ScreeningState {
        override val effects: List<HostEffect> = listOf(HostEffect.SHOW_SCREENING)
    }

    /** The classifier let the call through. The pass-through rings the owner, so the call screen does not open yet. */
    data object Passed : ScreeningState {
        override val effects: List<HostEffect> = listOf(HostEffect.CLEAR_SCREENING)
    }

    /** The phone rings for the owner: the call notification with the note, and the ringtone. The reason is the note. */
    data object RingingForOwner : ScreeningState {
        override val effects: List<HostEffect> = listOf(HostEffect.CLEAR_SCREENING, HostEffect.SHOW_RINGING)
    }

    /** The ring stopped: the owner answered or declined, the time ran out, the caller left, or an error ended it. */
    data object RingEnded : ScreeningState {
        override val effects: List<HostEffect> = listOf(HostEffect.CLEAR_RINGING)
    }

    /** The owner answered the ring. The call stays up and the in-call screen of the host opens. */
    data object Answered : ScreeningState {
        override val effects: List<HostEffect> = listOf(HostEffect.OPEN_CALL)
    }

    /** The classifier ended the call as a sales call or an auto-dialer. */
    data object Dropped : ScreeningState {
        override val effects: List<HostEffect> = listOf(HostEffect.CLEAR_SCREENING, HostEffect.SHOW_DROPPED)
    }

    /** The screening stopped with no decision (the microphone failed) and the call is still up for the owner. */
    data object HandedOver : ScreeningState {
        override val effects: List<HostEffect> = listOf(HostEffect.CLEAR_SCREENING, HostEffect.OPEN_CALL)
    }

    /** The call left before the engine decided: the caller hung up, or the screening failed and the call ended. */
    data object Ended : ScreeningState {
        override val effects: List<HostEffect> = listOf(HostEffect.CLEAR_SCREENING)
    }
}

/** A state and its short English reason label. The label is empty while the call is in [ScreeningState.Screening]. */
data class ScreeningUpdate(
    val state: ScreeningState,
    val reason: String,
)

/**
 * The host listens here, for its screen and for its notes store.
 * Calls arrive on the screening thread, or on the thread that reports the end of the call.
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
