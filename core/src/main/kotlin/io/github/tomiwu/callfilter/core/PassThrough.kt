package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Option
import arrow.core.Some
import arrow.core.getOrElse

/*
 * The pass-through after a pass decision (issue #66). The call stays up and the phone rings for the owner.
 * The caller hears the `connecting` clip, then nothing: the uplink is muted with the Telecom mute and the
 * call stays ACTIVE. `Call.hold()` is not used: with one call it depends on the carrier, it stops the call
 * audio, and the app cannot play a clip while the call is held.
 * The machine is pure. The edge in `:screening` runs the effects and feeds the events.
 */

/** Where the pass-through stands. The last five are end states: no event changes them. */
enum class PassState(
    val finished: Boolean,
    val outcome: Option<CallOutcome>,
    val missed: Boolean = false,
) {
    /** The `connecting` clip plays. The uplink is live, so the caller hears it. */
    Connecting(false, None),

    /** The uplink is muted and the phone rings for the owner. */
    RingingForUser(false, None),

    Answered(true, Some(CallOutcome.AnsweredByYou)),
    Declined(true, Some(CallOutcome.DeclinedByYou)),
    TimedOut(true, Some(CallOutcome.NoAnswer)),

    /** The caller hung up. The call list shows the call as missed, with the note. */
    CallerLeft(true, Some(CallOutcome.CallerLeft), missed = true),

    /** An error ended the call. The note keeps the outcome of the classifier. */
    Failed(true, None),
}

/** What happens to the call. The edge reports each one. */
enum class PassEvent {
    /** The `connecting` clip ended, or failed to start (a failure is a [Failed] event). */
    ConnectingDone,

    UserAnswered,
    UserDeclined,

    /** The ring time passed and nobody answered. */
    RingTimeElapsed,

    CallerHungUp,

    /** An error from the edge: a clip, the route or the call control failed. */
    Failed,
}

/** One edge command. The edge runs the commands of a step in the given order. */
enum class PassEffect {
    /** Play `connecting` on the speaker with the uplink live. The edge reports [PassEvent.ConnectingDone] after it. */
    PlayConnecting,

    /** Telecom mute of the uplink. The call stays ACTIVE. */
    MuteUplink,

    /** The ringtone and the vibration (the ringer mode and Do Not Disturb apply) and the call notification. */
    StartRinging,

    StopRinging,
    UnmuteUplink,

    /** The earpiece, never the speaker. API 34 and later use `requestCallEndpointChange`. */
    RouteEarpiece,

    /** The in-call screen of the host app. */
    OpenCallScreen,

    /** Play `cannot_talk` on the speaker with the uplink live. */
    PlayCannotTalk,

    HangUp,

    /** The mute comes first, then the disconnect: the microphone never stays open on a failed call. */
    AbortCall,
}

/** Which of the two clips of the pass-through the owner imported. */
data class PassClips(
    val connecting: Boolean,
    val cannotTalk: Boolean,
)

/** The next state, the commands to run, and the log word (`pass: <word>`). Ignored pairs have no word. */
data class PassStep(
    val state: PassState,
    val effects: List<PassEffect>,
    val log: Option<String>,
)

private data class PassRow(
    val next: PassState,
    val effects: List<PassEffect>,
    val log: String,
    /** The commands when `cannot_talk` is missing: no unmute and no message, only the hang-up. */
    val silentEffects: List<PassEffect> = effects,
)

private val ANSWER_EFFECTS =
    listOf(PassEffect.StopRinging, PassEffect.UnmuteUplink, PassEffect.RouteEarpiece, PassEffect.OpenCallScreen)

private val REFUSE_EFFECTS =
    listOf(PassEffect.StopRinging, PassEffect.UnmuteUplink, PassEffect.PlayCannotTalk, PassEffect.HangUp)

private val REFUSE_SILENT_EFFECTS = listOf(PassEffect.StopRinging, PassEffect.HangUp)

private fun refuse(
    next: PassState,
    word: String,
): PassRow = PassRow(next, REFUSE_EFFECTS, word, REFUSE_SILENT_EFFECTS)

private fun live(
    state: PassState,
    vararg rows: Pair<PassEvent, PassRow>,
): Map<Pair<PassState, PassEvent>, PassRow> = rows.associate { (event, row) -> (state to event) to row }

/** Only the live states move. A pair that is not in the table changes nothing: an end state is final. */
private val TRANSITIONS: Map<Pair<PassState, PassEvent>, PassRow> =
    live(
        PassState.Connecting,
        PassEvent.ConnectingDone to
            PassRow(PassState.RingingForUser, listOf(PassEffect.MuteUplink, PassEffect.StartRinging), "ringing"),
        PassEvent.CallerHungUp to PassRow(PassState.CallerLeft, emptyList(), "caller_left"),
        PassEvent.Failed to PassRow(PassState.Failed, listOf(PassEffect.AbortCall), "failed"),
    ) +
        live(
            PassState.RingingForUser,
            PassEvent.UserAnswered to PassRow(PassState.Answered, ANSWER_EFFECTS, "answered"),
            PassEvent.UserDeclined to refuse(PassState.Declined, "declined"),
            PassEvent.RingTimeElapsed to refuse(PassState.TimedOut, "timeout"),
            PassEvent.CallerHungUp to PassRow(PassState.CallerLeft, listOf(PassEffect.StopRinging), "caller_left"),
            PassEvent.Failed to
                PassRow(PassState.Failed, listOf(PassEffect.StopRinging, PassEffect.AbortCall), "failed"),
        )

/** The step for [event] in [state]. A pair with no row (an end state, or an event that does not fit) changes none. */
fun passStep(
    state: PassState,
    event: PassEvent,
    clips: PassClips,
): PassStep =
    Option
        .fromNullable(TRANSITIONS[state to event])
        .map { row -> PassStep(row.next, effectsOf(row, clips), Some(row.log)) }
        .getOrElse { PassStep(state, emptyList(), None) }

private fun effectsOf(
    row: PassRow,
    clips: PassClips,
): List<PassEffect> = if (clips.cannotTalk) row.effects else row.silentEffects

/**
 * The first step after the pass decision: the `connecting` clip plays with the uplink live.
 * A missing clip follows [ClipAction.MuteAndRing]: mute the caller, ring the owner, say nothing.
 */
fun passStart(clips: PassClips): PassStep =
    if (clips.connecting) {
        PassStep(PassState.Connecting, listOf(PassEffect.PlayConnecting), None)
    } else {
        passStep(PassState.Connecting, PassEvent.ConnectingDone, clips)
    }

const val MIN_RING_TIME_SECONDS = 10
const val MAX_RING_TIME_SECONDS = 40
const val DEFAULT_RING_TIME_SECONDS = 20

private const val MS_PER_RING_SECOND = 1_000L

/** Keeps a stored ring time inside the range that the setting allows. */
fun clampRingTimeSeconds(seconds: Int): Int = seconds.coerceIn(MIN_RING_TIME_SECONDS, MAX_RING_TIME_SECONDS)

/** How long the phone rings for the owner, in milliseconds. */
fun ringTimeMillis(seconds: Int): Long = clampRingTimeSeconds(seconds) * MS_PER_RING_SECOND
