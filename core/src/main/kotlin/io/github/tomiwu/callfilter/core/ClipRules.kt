package io.github.tomiwu.callfilter.core

/** What the flow does at one clip point. [Play] is the normal case. The others are the rules for a missing clip. */
enum class ClipAction {
    /** The clip is there: play it. */
    Play,

    /** `connecting` is missing: mute the caller, ring the owner, say nothing. */
    MuteAndRing,

    /** `ask_again` is missing: ask no second question. The call passes as Unclear. */
    PassUnclear,

    /** `cannot_talk` is missing: hang up with no message. */
    HangUpSilently,
}

/**
 * The extra clips next to the greeting, all in the voice of the owner (rule D3).
 * [key] is the name in the issue and the log. [fileName] is the app-private copy.
 * [whenMissing] is the rule that applies when the owner imported no clip for the slot.
 */
enum class ClipSlot(
    val key: String,
    val whenMissing: ClipAction,
) {
    Connecting("connecting", ClipAction.MuteAndRing),
    AskAgain("ask_again", ClipAction.PassUnclear),
    CannotTalk("cannot_talk", ClipAction.HangUpSilently),
    ;

    val fileName: String get() = "$key.wav"
}

/** The missing-clip rules: a present clip plays, a missing clip gives the fallback of its slot. */
fun clipAction(
    slot: ClipSlot,
    present: Boolean,
): ClipAction = if (present) ClipAction.Play else slot.whenMissing

/** The text of a clip status row: the imported name (or the file name of the slot) and the length. */
fun clipSummary(
    slot: ClipSlot,
    storedName: String,
    durationMillis: Long,
): String = greetingSummary(storedName, slot.fileName, durationMillis)
