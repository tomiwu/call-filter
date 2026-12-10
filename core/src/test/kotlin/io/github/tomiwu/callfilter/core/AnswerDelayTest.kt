package io.github.tomiwu.callfilter.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** A fake clock that moves only when the code under test sleeps. No real sleep in a test. */
private class FakeTime {
    var nowMs = 0L
    val sleeps = mutableListOf<Long>()
    val clock = ElapsedClockPort { nowMs }

    fun sleep(ms: Long) {
        sleeps.add(ms)
        nowMs += ms
    }

    fun await(
        delayMs: Long,
        state: (Long) -> RingingCall,
    ): AnswerDelayVerdict = awaitAnswerTime({ state(nowMs) }, clock, ::sleep, delayMs)
}

class AnswerDelayTest {
    private val time = FakeTime()

    @Test
    fun `the filter answers when the delay has passed and the call still rings`() {
        val verdict = time.await(5_000) { RingingCall.Ringing }

        assertEquals(AnswerDelayVerdict.AnswerNow, verdict)
        assertEquals(5_000, time.nowMs)
    }

    @Test
    fun `the filter does not answer before the delay has passed`() {
        val seen = mutableListOf<Long>()

        time.await(5_000) { now -> RingingCall.Ringing.also { seen.add(now) } }

        assertEquals(true, seen.dropLast(1).all { it < 5_000 })
    }

    @Test
    fun `the user answers during the delay so the filter does not screen the call`() {
        val verdict = time.await(10_000) { now -> if (now >= 3_000) RingingCall.Answered else RingingCall.Ringing }

        assertEquals(AnswerDelayVerdict.UserAnswered, verdict)
        assertEquals(3_000, time.nowMs)
    }

    @Test
    fun `the user rejects during the delay so the filter does not answer`() {
        val verdict = time.await(10_000) { now -> if (now >= 4_000) RingingCall.Ended else RingingCall.Ringing }

        assertEquals(AnswerDelayVerdict.CallEnded, verdict)
        assertEquals(4_000, time.nowMs)
    }

    @Test
    fun `the caller hangs up during the delay so the filter does not answer`() {
        val verdict = time.await(10_000) { now -> if (now >= 2_000) RingingCall.Ended else RingingCall.Ringing }

        assertEquals(AnswerDelayVerdict.CallEnded, verdict)
        assertEquals(2_000, time.nowMs)
    }

    @Test
    fun `a delay of zero answers at once with no sleep`() {
        val verdict = time.await(0) { RingingCall.Ringing }

        assertEquals(AnswerDelayVerdict.AnswerNow, verdict)
        assertEquals(emptyList<Long>(), time.sleeps)
    }

    @Test
    fun `a call that ended before the first check is not answered even with a delay of zero`() {
        assertEquals(AnswerDelayVerdict.CallEnded, time.await(0) { RingingCall.Ended })
        assertEquals(AnswerDelayVerdict.UserAnswered, time.await(0) { RingingCall.Answered })
    }

    @Test
    fun `the wait sleeps in short steps and never past the end of the delay`() {
        time.await(120) { RingingCall.Ringing }

        assertEquals(listOf(50L, 50L, 20L), time.sleeps)
    }

    @Test
    fun `the verdict waits for the time that is left`() {
        assertEquals(AnswerDelayVerdict.Wait(4_000), answerDelayVerdict(RingingCall.Ringing, 1_000, 5_000))
        assertEquals(AnswerDelayVerdict.AnswerNow, answerDelayVerdict(RingingCall.Ringing, 5_000, 5_000))
        assertEquals(AnswerDelayVerdict.AnswerNow, answerDelayVerdict(RingingCall.Ringing, 9_000, 5_000))
    }

    @Test
    fun `the time that already passed counts when the wait starts late`() {
        time.nowMs = 7_000

        val verdict = awaitAnswerTime({ RingingCall.Ringing }, time.clock, time::sleep, 5_000, startMs = 3_000)

        assertEquals(AnswerDelayVerdict.AnswerNow, verdict)
        assertEquals(8_000, time.nowMs)
    }

    @Test
    fun `the delay setting is kept between 0 and 30 seconds`() {
        assertEquals(0, clampAnswerDelaySeconds(-4))
        assertEquals(0, clampAnswerDelaySeconds(0))
        assertEquals(17, clampAnswerDelaySeconds(17))
        assertEquals(30, clampAnswerDelaySeconds(30))
        assertEquals(30, clampAnswerDelaySeconds(31))
        assertEquals(10, DEFAULT_ANSWER_DELAY_SECONDS)
    }

    @Test
    fun `the delay in milliseconds comes from the seconds`() {
        assertEquals(5_000L, answerDelayMillis(5))
        assertEquals(0L, answerDelayMillis(0))
        assertEquals(30_000L, answerDelayMillis(99))
    }
}
