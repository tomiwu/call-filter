package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class UnknownCallScreeningTest {
    private val inventedContact = PhoneNumber("+48111000001")
    private val inventedUnknown = PhoneNumber("+48111000003")
    private val contacts = InMemoryContactsPort(setOf(inventedContact))
    private val log = CallLog()
    private val telegram = RecordingTelegramNotifier()
    private val enoughSilence =
        listOf(PostAnswerTimingEvent.Silence(1_000L).right(), PostAnswerTimingEvent.Silence(1_000L).right())

    private fun screen(
        number: PhoneNumber,
        timing: List<Either<CallFilterError, PostAnswerTimingEvent>>,
        speech: List<Either<CallFilterError, OfflineClassifierEvent>> = emptyList(),
        greetingStart: Either<CallFilterError, Unit> = Unit.right(),
        notifier: TelegramNotifierPort = LoggingNotifier(log, telegram),
    ): Either<CallFilterError, CallDecision> =
        screenIncomingCall(
            number,
            contacts,
            DEFAULT_REQUIRED_SILENCE_MS,
            ScreeningPorts(
                LoggingCallControl(log),
                ScriptedTimingPort(log, timing),
                LoggingGreetingPlayer(log, greetingStart),
                LoggingSpeechToText(log, ScriptedSpeechToTextPort(speech)),
                notifier,
            ),
        )

    private fun heard(text: String): Either<CallFilterError, OfflineClassifierEvent> =
        OfflineClassifierEvent.TranscriptHeard(text, 3_000L).right()

    @Test
    fun `contact rings with no answer, greeting, listen or notice`() {
        assertEquals(CallDecision.Ring.right(), screen(inventedContact, emptyList()))
        assertEquals(emptyList<String>(), log.entries)
    }

    @Test
    fun `obvious robocall is dropped before the greeting`() {
        val robocall = PostAnswerTimingEvent.RemoteSpeech(RemoteSpeechPattern.ObviousAutoDialer).right()

        assertEquals(CallDecision.Drop(SalesCategory.AutoDialer).right(), screen(inventedUnknown, listOf(robocall)))
        assertEquals(listOf("answer", "timing", "hangUp"), log.entries)
        assertEquals(emptyList<String>(), telegram.sent)
    }

    @Test
    fun `sales caller is greeted, classified and dropped without a Telegram notice`() {
        val result = screen(inventedUnknown, enoughSilence, listOf(heard("dzień dobry mam ofertę kredytu")))

        assertEquals(CallDecision.Drop(SalesCategory.Finance).right(), result)
        assertEquals(
            listOf("answer", "timing", "timing", "greeting-start", "greeting-done", "stt-start", "stt-stop", "hangUp"),
            log.entries,
        )
        assertEquals(emptyList<String>(), telegram.sent)
    }

    @Test
    fun `courier is greeted, kept connected and reported to Telegram`() {
        val result = screen(inventedUnknown, enoughSilence, listOf(heard("kurier z paczką")))

        assertEquals(CallDecision.Pass(PassReason.Courier).right(), result)
        assertEquals(
            listOf(
                "answer",
                "timing",
                "timing",
                "greeting-start",
                "greeting-done",
                "stt-start",
                "stt-stop",
                "telegram",
            ),
            log.entries,
        )
        assertEquals(listOf(passMessageText(inventedUnknown, PassReason.Courier)), telegram.sent)
    }

    @Test
    fun `a failed Telegram send is reported and the call stays connected`() {
        val failure = CallFilterError.TelegramSendFailed("HTTP 500")

        val result =
            screen(inventedUnknown, enoughSilence, listOf(heard("kurier z paczką")), notifier = { failure.left() })

        assertEquals(failure.left(), result)
        assertEquals(false, log.entries.contains("hangUp"))
    }

    @Test
    fun `a greeting failure stops the flow and keeps the call connected`() {
        val failure = CallFilterError.GreetingStartFailed("no asset")

        val result = screen(inventedUnknown, enoughSilence, greetingStart = failure.left())

        assertEquals(failure.left(), result)
        assertEquals(listOf("answer", "timing", "timing", "greeting-start"), log.entries)
    }

    @Test
    fun `a timing failure stops the flow and keeps the call connected`() {
        val failure = CallFilterError.InvalidSilenceWindow("mic lost")

        assertEquals(failure.left(), screen(inventedUnknown, listOf(failure.left())))
        assertEquals(listOf("answer", "timing"), log.entries)
    }

    @Test
    fun `a speech failure stops the flow and keeps the call connected`() {
        val failure = CallFilterError.SpeechToTextFailed("read", "mic lost")

        assertEquals(failure.left(), screen(inventedUnknown, enoughSilence, listOf(failure.left())))
        assertEquals(false, log.entries.contains("hangUp"))
        assertEquals(emptyList<String>(), telegram.sent)
    }

    @Test
    fun `each decision maps to its edge action`() {
        assertEquals(CallAction.Ring, CallDecision.Ring.action)
        assertEquals(CallAction.Drop(SalesCategory.Sales), CallDecision.Drop(SalesCategory.Sales).action)
        assertEquals(CallAction.Pass(PassReason.KnowsMe), CallDecision.Pass(PassReason.KnowsMe).action)
    }
}
