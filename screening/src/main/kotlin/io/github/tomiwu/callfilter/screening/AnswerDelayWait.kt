package io.github.tomiwu.callfilter.screening

import android.telecom.Call
import arrow.core.Either
import io.github.tomiwu.callfilter.core.AnswerDelayVerdict
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.RingingCall
import io.github.tomiwu.callfilter.core.awaitAnswerTime
import io.github.tomiwu.callfilter.core.catching

/**
 * The ring state of a call for the delay rule. After the user taps Answer, Telecom can still show the state
 * RINGING for a moment, so [answerRequested] counts as an answer too.
 */
internal fun ringingCallOf(
    state: Int,
    answerRequested: Boolean,
): RingingCall =
    when {
        isEndedCallState(state) -> RingingCall.Ended
        isAnswered(state, answerRequested) -> RingingCall.Answered
        else -> RingingCall.Ringing
    }

private fun isAnswered(
    state: Int,
    answerRequested: Boolean,
): Boolean = answerRequested || state in ANSWERED_STATES

private val ANSWERED_STATES = setOf(Call.STATE_ACTIVE, Call.STATE_HOLDING)

/**
 * Blocks until the ring delay of [call] has passed or the ring has ended, as the pure rule in `:core` decides.
 * [startMs] is the time that the ring began. A failure of the wait is a Left value, and the call keeps ringing.
 */
internal fun awaitRingDelay(
    deps: ScreeningDeps,
    call: ScreenedCall,
    delayMs: Long,
    startMs: Long,
    answerRequested: () -> Boolean,
): Either<CallFilterError, AnswerDelayVerdict> =
    catching("answer delay") {
        awaitAnswerTime(
            { ringingCallOf(call.state, answerRequested()) },
            deps.clock,
            deps::sleep,
            delayMs,
            startMs,
        )
    }

/** The log line for a delay that ended with no answer. It holds no number. */
internal fun delayEndLine(verdict: AnswerDelayVerdict): String =
    when (verdict) {
        AnswerDelayVerdict.UserAnswered -> "the user answered: the filter does not screen this call"
        AnswerDelayVerdict.CallEnded -> "the call ended: the filter does not answer"
        else -> "answer now"
    }
