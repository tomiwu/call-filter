package io.github.tomiwu.callfilter.core

const val MIN_ANSWER_DELAY_SECONDS = 0
const val MAX_ANSWER_DELAY_SECONDS = 30
const val DEFAULT_ANSWER_DELAY_SECONDS = 10

private const val MS_PER_SECOND = 1_000L
private const val POLL_STEP_MS = 50L

/** Keeps a stored delay inside the range that the setting allows. */
fun clampAnswerDelaySeconds(seconds: Int): Int = seconds.coerceIn(MIN_ANSWER_DELAY_SECONDS, MAX_ANSWER_DELAY_SECONDS)

/** The ring delay in milliseconds for a delay in seconds. */
fun answerDelayMillis(seconds: Int): Long = clampAnswerDelaySeconds(seconds) * MS_PER_SECOND

/** What the call does while the phone rings. The edge reads it from the Telecom call state. */
enum class RingingCall {
    /** The call rings and nobody has answered it. */
    Ringing,

    /** The user answered the call. */
    Answered,

    /** The caller hung up, or the user rejected the call. */
    Ended,
}

/** What the filter does at one point of the ring delay. */
sealed interface AnswerDelayVerdict {
    /** The delay has passed and the call still rings: the filter answers and screens the call. */
    data object AnswerNow : AnswerDelayVerdict

    /** The delay runs. [remainingMs] is the time left. */
    data class Wait(
        val remainingMs: Long,
    ) : AnswerDelayVerdict

    /** The user answered during the delay: the filter does not screen this call. */
    data object UserAnswered : AnswerDelayVerdict

    /** The call ended during the delay (the caller hung up or the user rejected it): the filter does nothing. */
    data object CallEnded : AnswerDelayVerdict
}

/** The verdict for one call state, [elapsedMs] after the ring started, with a delay of [delayMs]. */
fun answerDelayVerdict(
    state: RingingCall,
    elapsedMs: Long,
    delayMs: Long,
): AnswerDelayVerdict =
    when (state) {
        RingingCall.Ringing -> ringVerdict(elapsedMs, delayMs)
        else -> endVerdict(state)
    }

private fun endVerdict(state: RingingCall): AnswerDelayVerdict =
    if (state == RingingCall.Answered) AnswerDelayVerdict.UserAnswered else AnswerDelayVerdict.CallEnded

private fun ringVerdict(
    elapsedMs: Long,
    delayMs: Long,
): AnswerDelayVerdict =
    if (elapsedMs >= delayMs) AnswerDelayVerdict.AnswerNow else AnswerDelayVerdict.Wait(delayMs - elapsedMs)

/**
 * Waits for the end of the ring delay, or for the end of the ring. It gives AnswerNow, UserAnswered or CallEnded,
 * never Wait. [state] reads the call state. [sleep] blocks for the given milliseconds: the edge passes the real
 * one, a test passes a fake that moves its clock. Call it off the main thread.
 */
tailrec fun awaitAnswerTime(
    state: () -> RingingCall,
    clock: ElapsedClockPort,
    sleep: (Long) -> Unit,
    delayMs: Long,
    startMs: Long = clock.nowMs(),
): AnswerDelayVerdict =
    when (val verdict = answerDelayVerdict(state(), clock.nowMs() - startMs, delayMs)) {
        is AnswerDelayVerdict.Wait -> {
            sleep(minOf(verdict.remainingMs, POLL_STEP_MS))
            awaitAnswerTime(state, clock, sleep, delayMs, startMs)
        }

        else -> {
            verdict
        }
    }
