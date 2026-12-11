package io.github.tomiwu.callfilter.screening

import arrow.core.Either
import io.github.tomiwu.callfilter.app.audio.CancellableGreeting
import io.github.tomiwu.callfilter.core.CallControlPort
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.ContactsPort
import io.github.tomiwu.callfilter.core.ElapsedClockPort
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.ScreeningResult

/** Edge: what the coordinator needs from the device. A fake takes its place in a unit test. */
internal interface ScreeningDeps {
    val contacts: ContactsPort

    /** Where the note of each screened call goes. */
    val notes: NoteSaver

    fun filterEnabled(): Boolean

    /** How long an unknown call rings before the filter answers it, in milliseconds. 0 answers at once. */
    fun answerDelayMs(): Long

    /** The clock and the sleep of the ring delay. A fake moves its own time, so a test does not wait. */
    val clock: ElapsedClockPort

    fun sleep(ms: Long)

    /** A new greeting player. The coordinator asks it whether a greeting exists before it takes a call. */
    fun newGreeting(): CancellableGreeting

    /** The microphone, the timing, the speech-to-text and the notifier for one call. Nothing opens yet. */
    fun newSession(greeting: CancellableGreeting): ScreeningSession

    fun newControl(call: ScreenedCall): ScreenControl

    /** The last audio route that Telecom reported. The speaker check reads it. */
    fun noteAudioRoute(route: Int)
}

/** The resources of one screened call. [close] must run when the flow ends. */
internal interface ScreeningSession : AutoCloseable {
    /** Runs the blocking flow of `:core`. Call it off the main thread. */
    fun screen(
        number: PhoneNumber,
        contacts: ContactsPort,
        control: CallControlPort,
    ): Either<CallFilterError, ScreeningResult>

    /** The call ended: the greeting wait and the microphone reads stop at once. It can run more than once. */
    fun stopReads()
}

/** The call control of one screened call, with the reset that runs when the call leaves. */
internal interface ScreenControl : CallControlPort {
    /** Puts the call volume and the microphone mute back. */
    fun restore()

    /** True when the screening left the call connected for the owner, so no drop ended it. */
    val handedOver: Boolean
}

/** The resources and the call control of one call that the engine took. */
internal class TakenCall(
    val call: ScreenedCall,
    val session: ScreeningSession,
    val control: ScreenControl,
)
