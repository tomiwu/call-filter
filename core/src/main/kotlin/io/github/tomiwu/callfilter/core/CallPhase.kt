package io.github.tomiwu.callfilter.core

/** What the user sees for one call. A call that has ended leaves the registry, so it has no phase. */
enum class CallPhase {
    /** The call rings and waits for Answer or Decline. */
    Ringing,

    /** The call is connected, dialing, or on hold. The user can hang up, mute, or use the speaker. */
    Ongoing,
}
