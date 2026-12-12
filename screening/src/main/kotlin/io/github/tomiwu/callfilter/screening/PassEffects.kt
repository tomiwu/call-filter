package io.github.tomiwu.callfilter.screening

import arrow.core.Either
import arrow.core.flatMap
import arrow.core.right
import io.github.tomiwu.callfilter.app.audio.CancellableGreeting
import io.github.tomiwu.callfilter.app.logWarn
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.PassClips
import io.github.tomiwu.callfilter.core.PassEffect
import io.github.tomiwu.callfilter.core.PassEvent
import io.github.tomiwu.callfilter.core.catching
import io.github.tomiwu.callfilter.core.playGreeting

/** The two clips of the pass-through: `connecting` before the ring, `cannot_talk` after a decline or a timeout. */
internal class PassClipPlayers(
    val connecting: CancellableGreeting,
    val cannotTalk: CancellableGreeting,
) {
    /** Which clips the owner imported. A missing clip follows the rule of its slot (`:core`). */
    fun present(): PassClips = PassClips(connecting.check().isRight(), cannotTalk.check().isRight())

    /** The caller hung up: stop a clip that plays. */
    fun cancel() {
        connecting.cancel()
        cannotTalk.cancel()
    }
}

/**
 * Edge: runs one command of the pass-through machine ([PassEffect]) on the call.
 * The note text of the ring notification comes from [noteText]. The end of the ring time comes back
 * as [PassEvent.RingTimeElapsed] through the function that [run] gets.
 * A command that throws gives an error value. Logs hold the command name and a class name only.
 */
internal class PassEffects(
    private val call: ScreenedCall,
    private val control: ScreenControl,
    private val clips: PassClipPlayers,
    private val timer: RingTimer,
    private val ringTimeMs: Long,
) {
    @Volatile
    private var ring: Cancellation = Cancellation { }

    @Volatile
    var noteText: String = ""

    /** The detail block of the ring screen (category, who, about, parcel, call back). */
    @Volatile
    var detail: List<String> = emptyList()

    fun callLive(): Boolean = control.callLive()

    fun clipsPresent(): PassClips = clips.present()

    fun cancelClips() = clips.cancel()

    fun cancelRing() = ring.cancel()

    private val actions: Map<PassEffect, (emit: (PassEvent) -> Unit) -> Either<CallFilterError, Unit>> =
        mapOf(
            PassEffect.PlayConnecting to { _ -> playConnecting() },
            PassEffect.MuteUplink to { _ -> control.muteUplink().right() },
            PassEffect.StartRinging to ::startRinging,
            PassEffect.StopRinging to { _ -> stopRinging() },
            PassEffect.UnmuteUplink to { _ -> control.unmuteUplink().right() },
            PassEffect.RouteEarpiece to { _ -> control.routeToEarpiece().right() },
            PassEffect.OpenCallScreen to { _ -> call.report(ScreeningState.Answered, "").right() },
            PassEffect.PlayCannotTalk to { _ -> playCannotTalk() },
            PassEffect.HangUp to { _ -> control.hangUp().right() },
            PassEffect.AbortCall to { _ -> control.abortScreening().right() },
        )

    fun run(
        effect: PassEffect,
        emit: (PassEvent) -> Unit,
    ): Either<CallFilterError, Unit> =
        catching("pass ${effect.name}") { actions.getValue(effect)(emit) }
            .flatMap { result -> result }
            .onLeft { error -> logWarn("pass", "${effect.name} failed: ${error::class.java.simpleName}") }

    private fun playConnecting(): Either<CallFilterError, Unit> =
        control.noteRoute("connecting-start").let {
            control.unmuteUplink()
            playGreeting(clips.connecting)
        }

    private fun playCannotTalk(): Either<CallFilterError, Unit> =
        control.noteRoute("cannot-talk-start").let { playGreeting(clips.cannotTalk) }

    private fun startRinging(emit: (PassEvent) -> Unit): Either<CallFilterError, Unit> =
        call.report(ScreeningState.RingingForOwner, noteText).right().also {
            ring = timer.schedule(ringTimeMs) { emit(PassEvent.RingTimeElapsed) }
        }

    private fun stopRinging(): Either<CallFilterError, Unit> =
        call.report(ScreeningState.RingEnded, "").right().also { cancelRing() }
}
