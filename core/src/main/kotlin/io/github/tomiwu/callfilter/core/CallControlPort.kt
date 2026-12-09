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

    /**
     * True only when the call is connected (Telecom ACTIVE) and the audio path is up.
     * After the answer Telecom has the state ANSWERED, which the in-call app sees as RINGING, until the
     * network confirms the connection. A drop must not end a call that never connected.
     */
    fun callConnected(): Boolean

    /** True while the call is ringing or connected. False after the caller or the app ended it. */
    fun callLive(): Boolean

    /** Logs the call audio route and mode at [stage] (for example "greeting-start"). It changes nothing. */
    fun noteRoute(stage: String)

    /** Ends the call for the caller. Used for a drop decision. */
    fun hangUp()

    /**
     * Ends an answered call after a failure. The edge mutes the microphone first,
     * so the caller never hears the room on an open line.
     */
    fun abortScreening()

    /**
     * Stops the screening on an answered call and leaves the call connected for the owner.
     * The edge unmutes the microphone and does not disconnect. Used when the microphone fails after the answer.
     */
    fun handOverToOwner()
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

/**
 * Ends a failed screening. A call that already ended needs nothing. A microphone failure keeps the call
 * for the owner. Every other failure ends the call.
 */
fun endFailedScreening(
    error: CallFilterError,
    control: CallControlPort,
) = when {
    !control.callLive() -> Unit
    error is CallFilterError.MicrophoneUnavailable -> control.handOverToOwner()
    else -> control.abortScreening()
}

/**
 * Runs the edge action of a decision. A drop ends the call only when the call is connected.
 * A call that never connected (Telecom ANSWERED, never ACTIVE) is left for the owner instead of dropped.
 */
fun performScreeningAction(
    action: CallAction,
    control: CallControlPort,
) = when {
    action is CallAction.Drop && !control.callConnected() -> control.handOverToOwner()
    else -> performCallAction(action, control)
}
