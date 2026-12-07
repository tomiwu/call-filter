package io.github.tomiwu.callfilter.core

/** Edge port to answer or leave an active call ringing. Tests use in-memory fakes. */
fun interface CallControlPort {
    fun answerAudioOnly()
}

fun performCallAction(
    action: CallAction,
    control: CallControlPort,
): Unit =
    when (action) {
        CallAction.Answer -> control.answerAudioOnly()
        else -> Unit
    }
