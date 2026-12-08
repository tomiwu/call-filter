package io.github.tomiwu.callfilter.core

import arrow.core.Either

/**
 * Edge port for the call microphone.
 * Android lets the app start a new capture only before the call is active. After the answer, a new start fails.
 * So the flow opens the microphone while the call still rings, and keeps it open to the end of the call.
 */
fun interface MicrophoneReadyPort {
    /** Opens the microphone and starts it, with a short retry. Blocks. A failure means: do not answer. */
    fun check(): Either<CallFilterError, Unit>
}
