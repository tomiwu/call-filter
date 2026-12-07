package io.github.tomiwu.callfilter.core

/** Edge port to answer or end an active call. Tests use in-memory fakes. */
interface CallControlPort {
    fun answerAudioOnly()

    /** Ends the call for the caller. Used only for a drop decision. */
    fun hangUp()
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
