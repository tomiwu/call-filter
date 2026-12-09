package io.github.tomiwu.callfilter.screening

import android.telecom.Call
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CallEndWatcherTest {
    private class FakeRegistrar : CallCallbackRegistrar {
        val calls = mutableListOf<String>()
        var callback: Call.Callback? = null

        override fun register(callback: Call.Callback) {
            calls.add("register")
            this.callback = callback
        }

        override fun unregister(callback: Call.Callback) {
            calls.add("unregister")
        }
    }

    @Test
    fun `the callback is registered before the block and unregistered after it on a worker thread`() {
        val registrar = FakeRegistrar()
        val worker =
            Thread {
                val result = untilCallEnds(registrar, {}, { "done" })
                registrar.calls.add("result=$result")
            }

        worker.start()
        worker.join(5_000)

        assertEquals(listOf("register", "unregister", "result=done"), registrar.calls)
    }

    @Test
    fun `the callback is unregistered when the block throws`() {
        val registrar = FakeRegistrar()

        val caught = runCatching { untilCallEnds<Unit>(registrar, {}, { error("boom") }) }.exceptionOrNull()

        assertEquals("boom", caught?.message)

        assertEquals(listOf("register", "unregister"), registrar.calls)
    }

    @Test
    fun `the ended states are disconnecting and disconnected, and the live states are not`() {
        assertEquals(true, isEndedCallState(Call.STATE_DISCONNECTING))
        assertEquals(true, isEndedCallState(Call.STATE_DISCONNECTED))
        assertEquals(false, isEndedCallState(Call.STATE_ACTIVE))
        assertEquals(false, isEndedCallState(Call.STATE_RINGING))
    }

    @Test
    fun `the end action runs for an ended state only`() {
        val seen = mutableListOf<Int>()

        endIfEnded(Call.STATE_ACTIVE) { seen.add(1) }
        endIfEnded(Call.STATE_DISCONNECTED) { seen.add(2) }

        assertEquals(listOf(2), seen)
    }
}
