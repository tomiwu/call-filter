package io.github.tomiwu.callfilter.core

/** Edge port to answer or end an active call. Tests use in-memory fakes. */
interface CallControlPort {
    fun answerAudioOnly()

    /**
     * Moves the call audio to the speaker at full call volume, so the microphone hears the greeting.
     * A third-party app cannot inject audio into the call. The speaker and the microphone are the only path.
     * The edge logs the result. A route that stays unconfirmed does not stop the flow.
     */
    fun routeToSpeaker()

    /** Ends the call for the caller. Used for a drop decision. */
    fun hangUp()

    /**
     * Ends an answered call after a failure. The edge mutes the microphone first,
     * so the caller never hears the room on an open line.
     */
    fun abortScreening()
}

fun performCallAction(
    action: CallAction,
    control: CallControlPort,
) {
    when (action) {
        CallAction.Answer -> control.answerAudioOnly()
        is CallAction.Drop -> control.hangUp()
        else -> Unit
    }
}
