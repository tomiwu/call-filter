package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** One test per row of the phase table in docs/screening-flow.md: the caller never hears his own voice. */
class UplinkMuteTest {
    private val unknown = PhoneNumber("+48111000003")
    private val contacts = InMemoryContactsPort(setOf(PhoneNumber("+48111000001")))
    private val log = CallLog()
    private val telegram = RecordingTelegramNotifier()
    private val enoughSilence =
        listOf(PostAnswerTimingEvent.Silence(1_000L).right(), PostAnswerTimingEvent.Silence(1_000L).right())

    private fun screen(
        speech: List<Either<CallFilterError, SpeechEvent>>,
        control: LoggingCallControl = LoggingCallControl(log),
        stt: SpeechToTextPort = LoggingSpeechToText(log, ScriptedSpeechToTextPort(speech)),
        greeting: GreetingPlayerPort = LoggingGreetingPlayer(log),
    ): Either<CallFilterError, CallDecision> =
        screenIncomingCall(
            unknown,
            contacts,
            DEFAULT_REQUIRED_SILENCE_MS,
            ScreeningPorts(
                control,
                ScriptedTimingPort(log, enoughSilence),
                greeting,
                LoggingMicrophone(log),
                stt,
                LoggingNotifier(log, telegram),
                { 0L },
                flowClassifier(),
                LoggingAskClip(log),
                { },
                LoggingPassThrough(log),
            ),
        ).map { it.decision }

    private fun heard(text: String): Either<CallFilterError, SpeechEvent> = SpeechEvent.Final(text).right()

    private fun entriesBetween(
        from: String,
        to: String,
    ): List<String> = log.entries.let { it.subList(it.indexOf(from) + 1, it.indexOf(to)) }

    @Test
    fun `ringing and silence window - speaker route, uplink live`() {
        screen(listOf(heard("kurier z paczką")))

        assertEquals("speaker", log.entries[log.entries.indexOf("timing") - 1])
        assertEquals(false, entriesBetween("answer", "greeting-start").contains("mute"))
    }

    @Test
    fun `greeting plays on the speaker with the uplink live`() {
        screen(listOf(heard("kurier z paczką")))

        assertEquals(false, entriesBetween("greeting-start", "greeting-done").contains("mute"))
        assertEquals(false, entriesBetween("speaker", "greeting-done").contains("mute"))
    }

    @Test
    fun `listening starts only after the uplink is muted`() {
        screen(listOf(heard("kurier z paczką")))

        assertEquals(
            listOf("greeting-done", "mute", "route:greeting-end", "stt-start"),
            log.entries.slice(
                log.entries.indexOf("greeting-done")..log.entries.indexOf("stt-start"),
            ),
        )
    }

    @Test
    fun `decision drop - muted, then hang up, no release`() {
        screen(listOf(heard("dzień dobry mam ofertę kredytu")))

        assertTrue(log.entries.indexOf("mute") < log.entries.indexOf("hangUp"))
        assertEquals(false, log.entries.contains("release"))
    }

    @Test
    fun `decision pass - the pass-through starts after the listen, before the Telegram notice, with no release`() {
        screen(listOf(heard("kurier z paczką")))

        assertEquals(
            listOf("mute", "route:greeting-end", "stt-start", "pass-begin", "telegram", "stt-stop"),
            log.entries.takeLast(6),
        )
        assertEquals(false, log.entries.contains("release"))
        assertEquals(false, log.entries.contains("hangUp"))
    }

    @Test
    fun `failure after the answer - muted, then abort`() {
        val failure = CallFilterError.SpeechToTextFailed("read", "mic lost")

        screen(listOf(failure.left()))

        assertTrue(log.entries.indexOf("mute") < log.entries.indexOf("abort"))
        assertEquals(false, log.entries.contains("release"))
    }

    @Test
    fun `microphone failure after the answer - the call goes to the owner`() {
        val dead = CallFilterError.MicrophoneUnavailable("audio read returned 0").left()

        screen(listOf(dead))

        assertEquals(true, log.entries.contains("hand-over"))
        assertEquals(false, log.entries.contains("abort"))
    }

    @Test
    fun `a listen that cannot start still ends with the mute on`() {
        val control = LoggingCallControl(log)
        val noStart =
            LoggingSpeechToText(
                log,
                ScriptedSpeechToTextPort(
                    emptyList(),
                    startResult = CallFilterError.SpeechToTextFailed("start", "busy").left(),
                ),
            )

        screen(emptyList(), control, noStart)

        assertTrue(log.entries.indexOf("mute") < log.entries.indexOf("stt-start"))
        assertTrue(control.muted)
        assertTrue(control.leaks.isEmpty())
    }

    @Test
    fun `a greeting that fails still mutes the uplink`() {
        val failing = LoggingGreetingPlayer(log, startResult = CallFilterError.GreetingStartFailed("no asset").left())
        val control = LoggingCallControl(log)

        screen(emptyList(), control, greeting = failing)

        assertEquals(listOf("mute", "route:greeting-end", "abort"), log.entries.takeLast(4).take(3))
        assertTrue(control.leaks.isEmpty())
    }

    @Test
    fun `no path leaves a live microphone on the loudspeaker after the greeting - drop`() {
        val control = LoggingCallControl(log)

        screen(listOf(heard("dzień dobry mam ofertę kredytu")), control)

        assertTrue(control.leaks.isEmpty(), "leaks: ${control.leaks}")
        assertTrue(control.muted && control.ended)
    }

    @Test
    fun `no path leaves a live microphone on the loudspeaker after the greeting - pass`() {
        val control = LoggingCallControl(log)

        screen(listOf(heard("kurier z paczką")), control)

        assertTrue(control.leaks.isEmpty(), "leaks: ${control.leaks}")
        assertEquals(true, control.muted, "the uplink stays muted while the phone rings for the owner")
        assertEquals(false, control.ended)
    }

    @Test
    fun `no path leaves a live microphone on the loudspeaker after the greeting - timeout`() {
        val control = LoggingCallControl(log)

        screen(listOf(SpeechEvent.Final("").right()), control)

        assertTrue(control.leaks.isEmpty(), "leaks: ${control.leaks}")
        assertTrue(control.muted || !control.onSpeaker)
    }

    @Test
    fun `no path leaves a live microphone on the loudspeaker after the greeting - error`() {
        val control = LoggingCallControl(log)

        screen(listOf(CallFilterError.SpeechToTextFailed("read", "mic lost").left()), control)

        assertTrue(control.leaks.isEmpty(), "leaks: ${control.leaks}")
        assertTrue(control.muted && control.ended)
    }

    @Test
    fun `no path leaves a live microphone on the loudspeaker after the greeting - call ended`() {
        val control = LoggingCallControl(log, liveChecks = 2)

        val result = screen(listOf(CallFilterError.CallEnded.left()), control)

        assertEquals(CallFilterError.CallEnded.left(), result)
        assertTrue(control.leaks.isEmpty(), "leaks: ${control.leaks}")
        assertTrue(control.muted)
    }

    @Test
    fun `ask again - the uplink is live while the clip plays and muted again before the next listen`() {
        val control = LoggingCallControl(log)

        screen(listOf(heard("halo"), heard("kurier z paczką")), control)

        assertEquals(
            listOf("unmute", "ask-start", "ask-done", "mute", "route:ask-end", "stt-discard"),
            log.entries.dropWhile { it != "unmute" }.take(6),
        )
        assertTrue(control.leaks.isEmpty(), "leaks: ${control.leaks}")
    }
}
