package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.None
import arrow.core.Option
import arrow.core.Some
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
    private var passResult: Either<CallFilterError, Unit> = Unit.right()
    private val passNotes = mutableListOf<Option<ScreeningNote>>()
    private var clock = ElapsedClockPort { 0L }
    private val timingLines = mutableListOf<String>()
    private val classifier = flowClassifier()
    private val enoughSilence =
        listOf(PostAnswerTimingEvent.Silence(1_000L).right(), PostAnswerTimingEvent.Silence(1_000L).right())

    private fun screen(
        number: PhoneNumber,
        timing: List<Either<CallFilterError, PostAnswerTimingEvent>>,
        speech: List<Either<CallFilterError, SpeechEvent>> = emptyList(),
        greeting: GreetingPlayerPort = LoggingGreetingPlayer(log),
        notifier: TelegramNotifierPort = LoggingNotifier(log, telegram),
    ): Either<CallFilterError, CallDecision> =
        screenResult(number, timing, speech, greeting, notifier).map { it.decision }

    private fun screenResult(
        number: PhoneNumber,
        timing: List<Either<CallFilterError, PostAnswerTimingEvent>>,
        speech: List<Either<CallFilterError, SpeechEvent>> = emptyList(),
        greeting: GreetingPlayerPort = LoggingGreetingPlayer(log),
        notifier: TelegramNotifierPort = LoggingNotifier(log, telegram),
    ): Either<CallFilterError, ScreeningResult> =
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
                classifier,
                LoggingAskClip(log),
                { line -> timingLines.add(line) },
                LoggingPassThrough(log, passResult, passNotes),
            ),
        )

    private fun heard(text: String): Either<CallFilterError, SpeechEvent> = SpeechEvent.Final(text).right()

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

        val result = screen(inventedUnknown, listOf(robocall))

        assertEquals(CallDecision.Drop(SalesCategory.AutoDialer).right(), result)
        assertEquals(
            listOf("greeting-check", "mic-check", "answer", "stt-preload", "speaker", "timing", "hangUp", "stt-stop"),
            log.entries,
        )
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
                "pass-begin",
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

    @Test
    fun `the timing line has the time from the result that decided to the action call and no words`() {
        var now = 0L
        clock = ElapsedClockPort { (now + 50L).also { now = it } }

        screen(inventedUnknown, enoughSilence, listOf(heard("kurier z paczką")))

        assertEquals(listOf("decision_ms=50 early=false category=courier p=0.90"), timingLines)
    }

    @Test
    fun `the timing line is written before the action runs`() {
        screen(inventedUnknown, enoughSilence, listOf(heard("dzień dobry mam ofertę kredytu")))

        assertEquals(1, timingLines.size)
        assertEquals(true, timingLines.single().startsWith("decision_ms=0 early=false category=finance p=0.95"))
    }

    @Test
    fun `an early decision on two partial results is logged as early`() {
        val partial = SpeechEvent.Partial("dzień dobry mam ofertę kredytu").right()

        val result = screen(inventedUnknown, enoughSilence, listOf(partial, partial))

        assertEquals(CallDecision.Drop(SalesCategory.Finance).right(), result)
        assertEquals(listOf("decision_ms=0 early=true category=finance p=0.95"), timingLines)
    }

    @Test
    fun `a robocall drop writes no timing line and its note has no category`() {
        val robocall = PostAnswerTimingEvent.RemoteSpeech(RemoteSpeechPattern.ObviousAutoDialer).right()

        val result = screenResult(inventedUnknown, listOf(robocall)).getOrNull()

        assertEquals(emptyList<String>(), timingLines)
        assertEquals(Some(ScreeningNote(NoteDecision.Dropped, "auto-dialer")), result?.note)
    }

    @Test
    fun `the note of a pass holds the category, the probability and the slots`() {
        val note = screenResult(inventedUnknown, enoughSilence, listOf(heard("kurier z paczką"))).getOrNull()?.note

        assertEquals(
            Some(
                NoteContent(
                    CallOutcome.Passed,
                    Some(CallerCategory.Courier),
                    Some(0.90),
                    NoteSlots.EMPTY.copy(company = Some("DPD")),
                    None,
                ),
            ),
            note?.getOrNull()?.content,
        )
        assertEquals(
            "Passed · Courier · DPD",
            note
                ?.getOrNull()
                ?.content
                ?.getOrNull()
                ?.let(::noteRow),
        )
    }

    @Test
    fun `a contact has no note`() {
        assertEquals(ScreeningResult(CallDecision.Ring, None).right(), screenResult(inventedContact, emptyList()))
    }

    @Test
    fun `an unsure caller hears the ask clip, then the joined answers pass the call`() {
        val result =
            screenResult(inventedUnknown, enoughSilence, listOf(heard("halo"), heard("kurier z paczką"))).getOrNull()

        assertEquals(CallDecision.Pass(PassReason.Courier), result?.decision)
        assertEquals(listOf("halo", "halo kurier z paczką"), classifier.texts)
        assertEquals(
            listOf("stt-start", "ask-check", "route:ask-start", "unmute", "ask-start", "ask-done", "mute"),
            log.entries.dropWhile { it != "stt-start" }.take(7),
        )
        assertEquals(1, log.entries.count { it == "stt-discard" })
        assertEquals(listOf(passMessageText(inventedUnknown, PassReason.Courier)), telegram.sent)
    }

    @Test
    fun `a caller who stays unclear after the ask passes with the note Unclear, passed`() {
        val result = screenResult(inventedUnknown, enoughSilence, listOf(heard("halo"), heard("halo"))).getOrNull()

        assertEquals(CallDecision.Pass(PassReason.Unclear), result?.decision)
        assertEquals(
            "Unclear, passed",
            result
                ?.note
                ?.getOrNull()
                ?.content
                ?.getOrNull()
                ?.let(::noteRow),
        )
        assertEquals(true, log.entries.contains("pass-begin"))
        assertEquals(false, log.entries.contains("hangUp"))
        assertEquals(1, telegram.sent.size)
        assertEquals(listOf("decision_ms=0 early=false category=marketing p=0.40"), timingLines)
    }

    @Test
    fun `a pass rings the owner and does not release the call at once`() {
        screen(inventedUnknown, enoughSilence, listOf(heard("kurier z paczką")))

        assertEquals(false, log.entries.contains("release"))
        assertEquals(1, log.entries.count { it == "pass-begin" })
    }

    @Test
    fun `the pass-through gets the note of the call`() {
        screenResult(inventedUnknown, enoughSilence, listOf(heard("kurier z paczką")))

        assertEquals(1, passNotes.size)
        assertEquals(true, passNotes.single().isSome())
    }

    @Test
    fun `a failed pass-through start is reported and sends no Telegram text`() {
        val failure = CallFilterError.GreetingStartFailed("connecting clip")
        passResult = failure.left()

        val result = screen(inventedUnknown, enoughSilence, listOf(heard("kurier z paczką")))

        assertEquals(failure.left(), result)
        assertEquals(emptyList<String>(), telegram.sent)
    }

    @Test
    fun `a drop never starts the pass-through`() {
        screen(inventedUnknown, enoughSilence, listOf(heard("kredyt na dobrych warunkach")))

        assertEquals(false, log.entries.contains("pass-begin"))
    }
}
