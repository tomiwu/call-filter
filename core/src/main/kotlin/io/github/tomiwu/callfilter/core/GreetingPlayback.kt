package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right

/** Upper bound from docs/PRD.md: greeting WAV under a few hundred kilobytes. */
const val GREETING_ASSET_MAX_BYTES: Long = 300_000

fun playGreeting(player: GreetingPlayerPort): Either<CallFilterError, Unit> =
    player.start().fold(
        { error -> error.left() },
        { player.awaitFinished() },
    )

/** Runs [block] and reports any exception as [CallFilterError.GreetingStartFailed]. */
fun <A> catchingGreetingStart(block: () -> A): Either<CallFilterError, A> =
    Either.catch(block).mapLeft { cause ->
        CallFilterError.GreetingStartFailed(cause.message ?: cause.javaClass.simpleName)
    }

fun greetingAssetSizeOk(byteCount: Long): Either<CallFilterError, Unit> =
    when {
        byteCount <= 0 -> {
            CallFilterError.InvalidGreetingAsset("byte count must be positive").left()
        }

        byteCount > GREETING_ASSET_MAX_BYTES -> {
            CallFilterError.InvalidGreetingAsset("byte count above budget").left()
        }

        else -> {
            Unit.right()
        }
    }

/**
 * The greeting reaches the caller only through the speaker and the microphone. So the speaker route is
 * confirmed again right before the greeting starts, and the route is logged at the start and at the end.
 * The uplink is muted as soon as the greeting ends, also when it failed. A live microphone next to the
 * loudspeaker would send the caller his own voice back. The listen starts only after the mute.
 */
fun playGreetingOnSpeaker(
    control: CallControlPort,
    player: GreetingPlayerPort,
): Either<CallFilterError, Unit> =
    if (!control.callLive()) {
        CallFilterError.CallEnded.left()
    } else {
        routeAndPlay(control, player)
    }

private fun routeAndPlay(
    control: CallControlPort,
    player: GreetingPlayerPort,
): Either<CallFilterError, Unit> =
    control
        .also { it.routeToSpeaker() }
        .also { it.noteRoute("greeting-start") }
        .let { playGreeting(player) }
        .also { control.muteUplink() }
        .also { control.noteRoute("greeting-end") }

/**
 * Plays the "ask again" clip. The uplink is live during the clip, like during the greeting: the microphone of
 * the phone carries the loudspeaker to the caller. It is muted again as soon as the clip ends, also when the
 * clip failed, and before the next listen starts.
 */
fun playAskClip(
    control: CallControlPort,
    player: GreetingPlayerPort,
): Either<CallFilterError, Unit> =
    if (!control.callLive()) {
        CallFilterError.CallEnded.left()
    } else {
        control
            .also { it.noteRoute("ask-start") }
            .also { it.unmuteUplink() }
            .let { playGreeting(player) }
            .also { control.muteUplink() }
            .also { control.noteRoute("ask-end") }
    }
