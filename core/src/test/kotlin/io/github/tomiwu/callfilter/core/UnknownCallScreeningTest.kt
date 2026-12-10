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
    private var liveChecks = Int.MAX_VALUE
    private var connected = true
    private var microphone: MicrophoneReadyPort = LoggingMicrophone(log)
    private var clock = ElapsedClockPort { 0L }
    private val enoughSilence =
        listOf(PostAnswerTimingEvent.Silence(1_000L).right(), PostAnswerTimingEvent.Silence(1_000L).right())

    private fun screen(
        number: PhoneNumber,
        timing: List<Either<CallFilterError, PostAnswerTimingEvent>>,
        speech: List<Either<CallFilterError, OfflineClassifierEvent>> = emptyList(),
        greeting: GreetingPlayerPort = LoggingGreetingPlayer(log),
        notifier: TelegramNotifierPort = LoggingNotifier(log, telegram),
    ): Either<CallFilterError, CallDecision> =
        screenIncomingCall(
            number,
            contacts,
            DEFAULT_REQUIRED_SILENCE_MS,
            ScreeningPorts(
                LoggingCallControl(log, liveChecks).also { it.connected = connected },
                ScriptedTimingPort(log, timing),
                greeting,
                microphone,
                LoggingSpeechToText(log, ScriptedSpeechToTextPort(speech)),
                notifier,
                { clock.nowMs() },
            ),
        )

    private fun heard(text: String): Either<CallFilterError, OfflineClassifierEvent> =
        OfflineClassifierEvent.TranscriptHeard(text, 3_000L).right()

    @Test
    fun `ten thousand speech reads before the silence do not overflow the stack`() {
        val chatter = List(10_000) { PostAnswerTimingEvent.RemoteSpeech(RemoteSpeechPattern.Other).right() }

        val result = screen(inventedUnknown, chatter + enoughSilence, listOf(heard("kurier z paczką")))

        assertEquals(CallDecision.Pass(PassReason.Courier).right(), result)
        assertEquals(10_002, log.entries.count { it == "timing" })
    }

    @Test
    fun `ten thousand short silence reads resolve to the greeting`() {
        val ticks = List(10_000) { PostAnswerTimingEvent.Silence(0L).right() }

        val result = screen(inventedUnknown, ticks + enoughSilence, listOf(heard("kurier z paczką")))

        assertEquals(CallDecision.Pass(PassReason.Courier).right(), result)
    }

    @Test
    fun `a silence window that runs past the time limit mutes and ends the call`() {
        val times = ArrayDeque(listOf(0L, 10_000L, SILENCE_WINDOW_LIMIT_MS + 1))
        val chatter = List(10) { PostAnswerTimingEvent.RemoteSpeech(RemoteSpeechPattern.Other).right() }

        clock = ElapsedClockPort { times.removeFirst() }

        val result = screen(inventedUnknown, chatter)

        assertEquals(CallFilterError.SilenceWindowTimedOut(SILENCE_WINDOW_LIMIT_MS).left(), result)
        assertEquals(
            listOf(
                "greeting-check",
                "mic-check",
                "answer",
                "stt-preload",
                "speaker",
                "timing",
                "timing",
                "abort",
                "stt-stop",
            ),
            log.entries,
        )
    }

    @Test
    fun `contact rings with no answer, greeting, listen or notice`() {
        assertEquals(CallDecision.Ring.right(), screen(inventedContact, emptyList()))
        assertEquals(emptyList<String>(), log.entries)
    }

    @Test
    fun `obvious robocall is dropped before the greeting`() {
        val robocall = PostAnswerTimingEvent.RemoteSpeech(RemoteSpeechPattern.ObviousAutoDialer).right()
        val stt = ScriptedSpeechToTextPort(emptyList())

        val result =
            screenIncomingCall(
                inventedUnknown,
                contacts,
                DEFAULT_REQUIRED_SILENCE_MS,
                ScreeningPorts(
                    LoggingCallControl(log),
                    ScriptedTimingPort(log, listOf(robocall)),
                    LoggingGreetingPlayer(log),
                    LoggingMicrophone(log),
                    LoggingSpeechToText(log, stt),
                    LoggingNotifier(log, telegram),
                    { clock.nowMs() },
                ),
            )

        assertEquals(CallDecision.Drop(SalesCategory.AutoDialer).right(), result)
        assertEquals(
            listOf("greeting-check", "mic-check", "answer", "stt-preload", "speaker", "timing", "hangUp", "stt-stop"),
            log.entries,
        )
        assertEquals(1, stt.stopCalls)
        assertEquals(0, stt.startCalls)
        assertEquals(emptyList<String>(), telegram.sent)
    }

    @Test
    fun `sales caller is greeted, classified and dropped without a Telegram notice`() {
        val result = screen(inventedUnknown, enoughSilence, listOf(heard("dzień dobry mam ofertę kredytu")))

        assertEquals(CallDecision.Drop(SalesCategory.Finance).right(), result)
        assertEquals(
            listOf(
                "greeting-check",
                "mic-check",
                "answer",
                "stt-preload",
                "speaker",
                "timing",
                "timing",
                "speaker",
                "route:greeting-start",
                "greeting-start",
                "greeting-done",
                "mute",
                "route:greeting-end",
                "stt-start",
                "hangUp",
                "stt-stop",
            ),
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
                "greeting-check",
                "mic-check",
                "answer",
                "stt-preload",
                "speaker",
                "timing",
                "timing",
                "speaker",
                "route:greeting-start",
                "greeting-start",
                "greeting-done",
                "mute",
                "route:greeting-end",
                "stt-start",
                "release",
                "telegram",
                "stt-stop",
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
    fun `a greeting failure mutes and ends the call instead of leaving an open line`() {
        val failure = CallFilterError.GreetingStartFailed("no asset")

        val result =
            screen(inventedUnknown, enoughSilence, greeting = LoggingGreetingPlayer(log, startResult = failure.left()))

        assertEquals(failure.left(), result)
        assertEquals(
            listOf(
                "greeting-check",
                "mic-check",
                "answer",
                "stt-preload",
                "speaker",
                "timing",
                "timing",
                "speaker",
                "route:greeting-start",
                "greeting-start",
                "mute",
                "route:greeting-end",
                "abort",
                "stt-stop",
            ),
            log.entries,
        )
    }

    @Test
    fun `a timing failure mutes and ends the call`() {
        val failure = CallFilterError.InvalidSilenceWindow("mic lost")

        assertEquals(failure.left(), screen(inventedUnknown, listOf(failure.left())))
        assertEquals(
            listOf("greeting-check", "mic-check", "answer", "stt-preload", "speaker", "timing", "abort", "stt-stop"),
            log.entries,
        )
    }

    @Test
    fun `a speech failure mutes and ends the call without a Telegram notice`() {
        val failure = CallFilterError.SpeechToTextFailed("read", "mic lost")

        assertEquals(failure.left(), screen(inventedUnknown, enoughSilence, listOf(failure.left())))
        assertEquals(true, log.entries.contains("abort"))
        assertEquals(false, log.entries.contains("hangUp"))
        assertEquals(emptyList<String>(), telegram.sent)
    }

    @Test
    fun `an unknown call with no greeting is not answered and keeps ringing`() {
        val missing = CallFilterError.InvalidGreetingAsset("no greeting imported")

        val result =
            screen(inventedUnknown, enoughSilence, greeting = LoggingGreetingPlayer(log, checkResult = missing.left()))

        assertEquals(missing.left(), result)
        assertEquals(listOf("greeting-check"), log.entries)
    }

    @Test
    fun `each decision maps to its edge action`() {
        assertEquals(CallAction.Ring, CallDecision.Ring.action)
        assertEquals(CallAction.Drop(SalesCategory.Sales), CallDecision.Drop(SalesCategory.Sales).action)
        assertEquals(CallAction.Pass(PassReason.KnowsMe), CallDecision.Pass(PassReason.KnowsMe).action)
    }

    @Test
    fun `an unknown call whose microphone does not start is not answered and keeps ringing`() {
        val broken = CallFilterError.MicrophoneUnavailable("start failed").left()

        val result =
            run {
                microphone = LoggingMicrophone(log, broken)
                screen(inventedUnknown, enoughSilence)
            }

        assertEquals(broken, result)
        assertEquals(listOf("greeting-check", "mic-check"), log.entries)
    }

    @Test
    fun `a contact rings with no microphone check`() {
        screen(inventedContact, emptyList())

        assertEquals(false, log.entries.contains("mic-check"))
    }

    @Test
    fun `a microphone failure after the answer keeps the call for the owner and does not disconnect`() {
        val dead = CallFilterError.MicrophoneUnavailable("audio read returned 0").left()

        val result = screen(inventedUnknown, listOf(dead))

        assertEquals(dead, result)
        assertEquals(true, log.entries.contains("hand-over"))
        assertEquals(false, log.entries.contains("abort"))
        assertEquals(false, log.entries.contains("hangUp"))
    }

    @Test
    fun `a caller who hangs up in the silence window ends the screening with no greeting and no abort`() {
        liveChecks = 0
        val chatter = List(3) { PostAnswerTimingEvent.RemoteSpeech(RemoteSpeechPattern.Other).right() }

        val result = screen(inventedUnknown, chatter)

        assertEquals(CallFilterError.CallEnded.left(), result)
        assertEquals(false, log.entries.contains("greeting-start"))
        assertEquals(false, log.entries.contains("abort"))
        assertEquals(false, log.entries.contains("hand-over"))
    }

    @Test
    fun `a call that ends before the greeting does not play the greeting`() {
        liveChecks = 1

        val result = screen(inventedUnknown, enoughSilence)

        assertEquals(CallFilterError.CallEnded.left(), result)
        assertEquals(false, log.entries.contains("greeting-start"))
        assertEquals(false, log.entries.contains("stt-start"))
        assertEquals(false, log.entries.contains("abort"))
    }

    @Test
    fun `a microphone failure after the call ended needs no hand-over`() {
        val control = LoggingCallControl(log, liveChecks = 0)

        endFailedScreening(CallFilterError.MicrophoneUnavailable("cancelled"), control)

        assertEquals(listOf("ended"), log.entries)
    }

    @Test
    fun `a drop on a call that never connected is left for the owner and not hung up`() {
        connected = false

        val result = screen(inventedUnknown, enoughSilence, listOf(heard("dzień dobry mam ofertę kredytu")))

        assertEquals(CallDecision.Drop(SalesCategory.Finance).right(), result)
        assertEquals(true, log.entries.contains("hand-over"))
        assertEquals(false, log.entries.contains("hangUp"))
    }

    @Test
    fun `a drop on a connected call hangs up`() {
        screen(inventedUnknown, enoughSilence, listOf(heard("dzień dobry mam ofertę kredytu")))

        assertEquals(true, log.entries.contains("hangUp"))
        assertEquals(false, log.entries.contains("hand-over"))
    }
}
