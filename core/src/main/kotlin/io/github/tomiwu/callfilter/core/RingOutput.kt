package io.github.tomiwu.callfilter.core

/** The ringer switch of the phone. The edge maps the system value to one of these. */
enum class RingerMode(
    val sound: Boolean,
    val vibrate: Boolean,
) {
    Normal(sound = true, vibrate = true),
    Vibrate(sound = false, vibrate = true),
    Silent(sound = false, vibrate = false),
}

/** What the phone does while it rings for the owner. */
data class RingOutput(
    val sound: Boolean,
    val vibrate: Boolean,
)

private val NO_RING = RingOutput(sound = false, vibrate = false)

/**
 * Sound and vibration for the ringer mode. Do Not Disturb gives none: the owner then sees the notice only.
 */
fun ringOutput(
    mode: RingerMode,
    doNotDisturb: Boolean,
): RingOutput = if (doNotDisturb) NO_RING else RingOutput(mode.sound, mode.vibrate)

private const val FULL_SCREEN_PERMISSION_SDK = 34

/**
 * True when the call alert cannot open a full screen: Android 14 and later, and the permission is off.
 * The default dialer gets the permission by default, but the owner can turn it off.
 */
fun fullScreenHintNeeded(
    sdkInt: Int,
    canUseFullScreenIntent: Boolean,
): Boolean = sdkInt >= FULL_SCREEN_PERMISSION_SDK && !canUseFullScreenIntent

/**
 * True when the call alert cannot open a full screen. Only Android 14 and later have the permission, so
 * [canUseFullScreenIntent] runs only then.
 */
fun fullScreenHint(
    sdkInt: Int,
    canUseFullScreenIntent: () -> Boolean,
): Boolean = sdkInt >= FULL_SCREEN_PERMISSION_SDK && fullScreenHintNeeded(sdkInt, canUseFullScreenIntent())

/** The note of the ring notification, or [fallback] when the note is blank. */
fun ringNoteText(
    note: String,
    fallback: String,
): String = note.ifBlank { fallback }
