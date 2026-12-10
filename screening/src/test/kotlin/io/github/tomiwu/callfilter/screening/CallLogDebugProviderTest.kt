package io.github.tomiwu.callfilter.screening

import arrow.core.None
import arrow.core.Some
import io.github.tomiwu.callfilter.app.FakeContext
import io.github.tomiwu.callfilter.app.settings.ScreeningSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CallLogDebugProviderTest {
    @Test
    fun `the answer delay command needs its method and a whole number`() {
        assertEquals(Some(5), answerDelayRequest(METHOD_ANSWER_DELAY, "5"))
        assertEquals(None, answerDelayRequest("other", "5"))
        assertEquals(None, answerDelayRequest(METHOD_ANSWER_DELAY, "five"))
        assertEquals(None, answerDelayRequest(METHOD_ANSWER_DELAY, null))
    }

    @Test
    fun `a valid command stores the delay and gives the stored value`() {
        val context = FakeContext()

        assertEquals(Some(5), answerDelayReply(context, METHOD_ANSWER_DELAY, "5"))
        assertEquals(5, ScreeningSettings(context).answerDelaySeconds())
        assertEquals(Some(30), answerDelayReply(context, METHOD_ANSWER_DELAY, "99"))
    }

    @Test
    fun `an invalid command or a missing context stores nothing`() {
        val context = FakeContext()

        assertEquals(None, answerDelayReply(context, "other", "5"))
        assertEquals(None, answerDelayReply(null, METHOD_ANSWER_DELAY, "5"))
        assertEquals(10, ScreeningSettings(context).answerDelaySeconds())
    }
}
