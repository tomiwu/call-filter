package io.github.tomiwu.callfilter.core

/** Whether the phone rings for an incoming call. */
enum class RingDecision {
    /** The phone rings: ringtone and vibration, as the ringer mode allows. */
    Ring,

    /** The phone makes no sound and no vibration. The filter screens the call. */
    Silent,
}

/** The ringer switch of the phone, as the edge reads it. */
enum class RingerMode(
    val sound: Boolean,
    val vibration: Boolean,
) {
    Silent(sound = false, vibration = false),
    Vibrate(sound = false, vibration = true),
    Normal(sound = true, vibration = true),
}

/** What the edge plays for a ringing call. */
data class RingOutput(
    val sound: Boolean,
    val vibration: Boolean,
)

/**
 * A contact call rings. An unknown call is silent when the filter will answer it, so the caller never
 * hears a ringtone that the filter would cut. An unknown call rings when no greeting can play, because
 * the filter then leaves the call for the user to answer.
 */
fun ringDecision(
    number: PhoneNumber,
    contacts: ContactsPort,
    greeting: GreetingPlayerPort,
): RingDecision =
    when (callerKind(number, contacts)) {
        CallerKind.Contact -> {
            RingDecision.Ring
        }

        is CallerKind.Unknown -> {
            greeting.check().fold(
                ifLeft = { RingDecision.Ring },
                ifRight = { RingDecision.Silent },
            )
        }
    }

/** A silent call gives nothing. A ringing call follows the ringer mode: Normal gives both, Vibrate gives vibration. */
fun ringOutput(
    decision: RingDecision,
    mode: RingerMode,
): RingOutput =
    when (decision) {
        RingDecision.Silent -> RingOutput(sound = false, vibration = false)
        RingDecision.Ring -> RingOutput(sound = mode.sound, vibration = mode.vibration)
    }
