package io.github.tomiwu.callfilter.screening

import android.telecom.Call
import io.github.tomiwu.callfilter.app.foldNullable

/**
 * Edge: the part of a Telecom call that the engine uses. A fake takes its place in a unit test,
 * because the platform class [Call] cannot be built in a JVM test.
 */
internal interface ScreenedCall {
    /** The same object for the same call. The engine keys its per-call data by it. */
    val key: Any

    /** A [Call.Details] direction, or [NO_DIRECTION] when the call has no details. */
    val direction: Int

    /** The scheme-specific part of the call handle, with no number written to any log. Null when none. */
    val handle: String?

    val state: Int

    /** When the call began, in milliseconds since the epoch. The call log uses the same time for its row. */
    val startedAtMs: Long

    val registrar: CallCallbackRegistrar

    fun answerAudioOnly()

    fun disconnect()

    fun report(
        state: ScreeningState,
        reason: String,
    )
}

internal const val NO_DIRECTION = -1

/** True for a call that comes in from the network. */
internal fun isIncomingDirection(direction: Int): Boolean = direction == Call.Details.DIRECTION_INCOMING

/** The adapter for a real Telecom call. It has no branch of its own. */
@Suppress("DEPRECATION")
internal class TelecomScreenedCall(
    private val call: Call,
    private val listener: ScreeningListener,
) : ScreenedCall {
    override val key: Any get() = call

    override val direction: Int get() = call.details.foldNullable({ NO_DIRECTION }) { details -> details.callDirection }

    override val handle: String? get() = call.details.foldNullable({ null }, ::handleOf)

    override val state: Int get() = call.state

    override val startedAtMs: Long get() = call.details.foldNullable({ 0L }) { details -> details.creationTimeMillis }

    override val registrar: CallCallbackRegistrar get() = telecomRegistrar(call)

    override fun answerAudioOnly() = call.answer(android.telecom.VideoProfile.STATE_AUDIO_ONLY)

    override fun disconnect() = call.disconnect()

    override fun report(
        state: ScreeningState,
        reason: String,
    ) = listener.onScreening(call, state, reason)
}

private fun handleOf(details: Call.Details): String? =
    details.handle.foldNullable({ null }) { uri -> uri.schemeSpecificPart }
