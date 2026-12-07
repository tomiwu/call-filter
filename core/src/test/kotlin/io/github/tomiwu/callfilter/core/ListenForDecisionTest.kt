package io.github.tomiwu.callfilter.core

import arrow.core.left
import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ListenForDecisionTest {
    @Test
    fun `decides drop from the first sales phrase and stops the listener`() {
        val stt =
            ScriptedSpeechToTextPort(
                listOf(
                    OfflineClassifierEvent.TranscriptHeard("", 100),
                    OfflineClassifierEvent.TranscriptHeard("dzien dobry mam oferte kredytu", 600),
                    OfflineClassifierEvent.TranscriptHeard("never read", 700),
                ).map { it.right() },
            )
        assertEquals(CallDecision.Drop(SalesCategory.Finance).right(), listenForDecision(stt))
        assertEquals(1, stt.startCalls)
        assertEquals(1, stt.stopCalls)
        assertEquals(2, stt.eventsRead)
    }

    @Test
    fun `decides pass from a courier phrase`() {
        val stt =
            ScriptedSpeechToTextPort(
                listOf(OfflineClassifierEvent.TranscriptHeard("jestem kurierem mam paczke", 400).right()),
            )
        assertEquals(CallDecision.Pass(PassReason.Courier).right(), listenForDecision(stt))
    }

    @Test
    fun `falls back to the unclear default after the listen timeout`() {
        val stt =
            ScriptedSpeechToTextPort(
                listOf(
                    OfflineClassifierEvent.TranscriptHeard("", 5_000).right(),
                    OfflineClassifierEvent.ListenTimeout(CLASSIFIER_UNCLEAR_TIMEOUT_MS).right(),
                ),
            )
        assertEquals(CLASSIFIER_UNCLEAR_DEFAULT.right(), listenForDecision(stt))
        assertEquals(1, stt.stopCalls)
    }

    @Test
    fun `reports a start failure and does not read or stop`() {
        val failure = CallFilterError.SpeechToTextFailed("start", "no mic").left()
        val stt = ScriptedSpeechToTextPort(emptyList(), startResult = failure)
        assertEquals(failure, listenForDecision(stt))
        assertEquals(0, stt.eventsRead)
        assertEquals(0, stt.stopCalls)
    }

    @Test
    fun `reports a read failure and still stops the listener`() {
        val failure = CallFilterError.SpeechToTextFailed("read", "audio error").left()
        val stt = ScriptedSpeechToTextPort(listOf(failure))
        assertEquals(failure, listenForDecision(stt))
        assertEquals(1, stt.stopCalls)
    }

    @Test
    fun `reports a classifier error and still stops the listener`() {
        val stt = ScriptedSpeechToTextPort(listOf(OfflineClassifierEvent.ListenTimeout(-1).right()))
        assertEquals(
            CallFilterError.InvalidClassifierListen("listened duration -1 ms must be non-negative").left(),
            listenForDecision(stt),
        )
        assertEquals(1, stt.stopCalls)
    }

    @Test
    fun `reports a stop failure after a decision`() {
        val failure = CallFilterError.SpeechToTextFailed("stop", "release failed").left()
        val stt =
            ScriptedSpeechToTextPort(
                listOf(OfflineClassifierEvent.TranscriptHeard("jestem kurierem", 300).right()),
                stopResult = failure,
            )
        assertEquals(failure, listenForDecision(stt))
    }

    @Test
    fun `keeps the read error when the stop also fails`() {
        val readFailure = CallFilterError.SpeechToTextFailed("read", "audio error")
        val stt =
            ScriptedSpeechToTextPort(
                listOf(readFailure.left()),
                stopResult = CallFilterError.SpeechToTextFailed("stop", "x").left(),
            )
        assertEquals(readFailure.left(), listenForDecision(stt))
    }

    @Test
    fun `scripted port fails when the script is exhausted`() {
        val stt = ScriptedSpeechToTextPort(emptyList())
        assertEquals(
            CallFilterError.SpeechToTextFailed("read", "script exhausted").left(),
            listenForDecision(stt),
        )
    }

    @Test
    fun `sttEvent keeps blank text as heard before the timeout`() {
        assertEquals(
            OfflineClassifierEvent.TranscriptHeard("", CLASSIFIER_UNCLEAR_TIMEOUT_MS - 1),
            sttEvent("", CLASSIFIER_UNCLEAR_TIMEOUT_MS - 1),
        )
    }

    @Test
    fun `sttEvent turns blank text at the timeout into ListenTimeout`() {
        assertEquals(
            OfflineClassifierEvent.ListenTimeout(CLASSIFIER_UNCLEAR_TIMEOUT_MS),
            sttEvent("  ", CLASSIFIER_UNCLEAR_TIMEOUT_MS),
        )
    }

    @Test
    fun `sttEvent keeps text as heard after the timeout`() {
        assertEquals(
            OfflineClassifierEvent.TranscriptHeard("halo", CLASSIFIER_UNCLEAR_TIMEOUT_MS + 5),
            sttEvent("halo", CLASSIFIER_UNCLEAR_TIMEOUT_MS + 5),
        )
    }
}
