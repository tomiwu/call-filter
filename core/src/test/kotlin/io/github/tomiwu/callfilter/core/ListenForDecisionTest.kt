package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ListenForDecisionTest {
    private val log = CallLog()
    private var nowMs = 0L
    private val lines = mutableListOf<String>()
    private val finance = assessmentOf(CallerCategory.Finance, 0.95, 0.80)
    private val courier = assessmentOf(CallerCategory.Courier, 0.95, 0.80)
    private val classifier =
        KeywordClassifier(
            mapOf(
                "kredyt" to finance,
                "kurier" to courier,
                "nowy numer" to assessmentOf(CallerCategory.KnownPerson, 0.70, 0.40),
                "oszust" to assessmentOf(CallerCategory.BankFraud, 0.90, 0.10),
                "inne" to assessmentOf(CallerCategory.Other, 0.60, 0.30),
            ),
        )

    private fun ports(
        stt: SpeechToTextPort,
        ask: GreetingPlayerPort = LoggingAskClip(log),
        control: CallControlPort = LoggingCallControl(log),
        clf: CallerClassifierPort = classifier,
    ) = ScreeningPorts(
        control,
        ScriptedTimingPort(log, emptyList()),
        LoggingGreetingPlayer(log),
        LoggingMicrophone(log),
        stt,
        LoggingNotifier(log, RecordingTelegramNotifier()),
        { nowMs },
        clf,
        ask,
        { line -> lines.add(line) },
        LoggingPassThrough(log),
    )

    private fun scripted(
        vararg events: Either<CallFilterError, SpeechEvent>,
        discard: Either<CallFilterError, Unit> = Unit.right(),
    ) = ScriptedSpeechToTextPort(events.toList(), discardResult = discard)

    private fun partial(text: String) = SpeechEvent.Partial(text).right()

    private fun final(text: String) = SpeechEvent.Final(text).right()

    private fun listen(
        stt: SpeechToTextPort,
        setting: UnclearSetting = UnclearSetting.Pass,
        ask: GreetingPlayerPort = LoggingAskClip(log),
    ): Either<CallFilterError, Heard> = listenForDecision(ports(stt, ask), setting)

    /** A speech port that moves the clock by [stepMs] before each event. */
    private fun clocked(
        stepMs: Long,
        event: SpeechEvent,
    ) = object : SpeechToTextPort {
        override fun start() = Unit.right()

        override fun nextEvent(): Either<CallFilterError, SpeechEvent> {
            nowMs += stepMs
            return event.right()
        }

        override fun discardHeard() = Unit.right()

        override fun stop() = Unit.right()
    }

    @Test
    fun `two sure partial results in a row decide early and the loop reads no more`() {
        val stt =
            scripted(
                partial("dzien dobry mam oferte"),
                partial("dzien dobry mam oferte kredytu"),
                partial("dzien dobry mam oferte kredytu"),
                partial("never read"),
            )

        val heard = listen(stt)

        assertEquals(Heard(DecisionStep.Drop(SalesCategory.Finance), finance, early = true, atMs = 0L).right(), heard)
        assertEquals(3, stt.eventsRead)
        assertEquals(1, stt.startCalls)
        assertEquals(0, stt.stopCalls)
    }

    @Test
    fun `a sure partial result with less than five words does not decide early`() {
        val stt = scripted(partial("oferta kredytu"), partial("oferta kredytu"), final("oferta kredytu"))

        val heard = listen(stt).getOrNull()

        assertEquals(false, heard?.early)
        assertEquals(DecisionStep.Drop(SalesCategory.Finance), heard?.step)
        assertEquals(3, stt.eventsRead)
    }

    @Test
    fun `an unsure partial result does not decide early and the final result decides`() {
        val stt = scripted(partial("witam inne"), partial("witam inne sprawy"), final("witam kurier z paczka"))

        assertEquals(Heard(DecisionStep.Pass(PassReason.Courier), courier, false, 0L).right(), listen(stt))
    }

    @Test
    fun `the final result decides a pass with the probability limit of the pass rule`() {
        val heard = listen(scripted(final("to jest nowy numer"))).getOrNull()

        assertEquals(DecisionStep.Pass(PassReason.NewNumber), heard?.step)
        assertEquals(false, heard?.early)
    }

    @Test
    fun `the time of the result that decided is in the result`() {
        nowMs = 1_000L

        assertEquals(1_200L, listen(clocked(200L, SpeechEvent.Final("kurier z paczka"))).getOrNull()?.atMs)
    }

    @Test
    fun `an unsure final result plays the ask clip once, listens again and classifies both answers`() {
        val stt = LoggingSpeechToText(log, scripted(final("halo halo"), final("tu kurier z paczka")))

        val heard = listen(stt)

        assertEquals(DecisionStep.Pass(PassReason.Courier), heard.getOrNull()?.step)
        assertEquals(listOf("halo halo", "halo halo tu kurier z paczka"), classifier.texts)
        assertEquals(
            listOf(
                "stt-start",
                "ask-check",
                "route:ask-start",
                "unmute",
                "ask-start",
                "ask-done",
                "mute",
                "route:ask-end",
                "stt-discard",
            ),
            log.entries,
        )
    }

    @Test
    fun `the partial results of the first answer do not count for the second answer`() {
        val stt = scripted(partial("dzien dobry mam oferte kredytu"), final("halo"), partial("halo"), final("halo"))

        val heard = listen(stt)

        assertEquals(DecisionStep.PassUnclear, heard.getOrNull()?.step)
        assertEquals(4, stt.eventsRead)
    }

    @Test
    fun `an answer that is still unclear after the ask passes as unclear`() {
        val stt = scripted(final("halo"), final("halo"))

        assertEquals(DecisionStep.PassUnclear, listen(stt).getOrNull()?.step)
        assertEquals(1, stt.discardCalls)
    }

    @Test
    fun `the class other after the ask passes as other`() {
        val stt = scripted(final("inne sprawy"), final("inne sprawy"))

        assertEquals(DecisionStep.Pass(PassReason.Other), listen(stt).getOrNull()?.step)
    }

    @Test
    fun `the setting Drop drops an unclear call after the ask`() {
        val stt = scripted(final("halo"), final("halo"))

        assertEquals(DecisionStep.Drop(SalesCategory.Unclear), listen(stt, UnclearSetting.Drop).getOrNull()?.step)
    }

    @Test
    fun `a bank fraud line with a small margin is asked about and then passes as unclear`() {
        val stt = scripted(final("oszust"), final("oszust"))

        assertEquals(DecisionStep.PassUnclear, listen(stt).getOrNull()?.step)
        assertEquals(1, stt.discardCalls)
    }

    @Test
    fun `a missing ask clip gives no second question and the call passes as unclear`() {
        val stt = scripted(final("halo"))
        val missing = CallFilterError.InvalidGreetingAsset("no ask_again imported")

        val heard = listen(stt, ask = LoggingAskClip(log, checkResult = missing.left()))

        assertEquals(DecisionStep.PassUnclear, heard.getOrNull()?.step)
        assertEquals(0, stt.discardCalls)
        assertEquals(listOf("ask-check"), log.entries)
    }

    @Test
    fun `the listen budget ends an answer that has only partial results`() {
        val missing = LoggingAskClip(log, checkResult = CallFilterError.CallEnded.left())

        val heard = listen(clocked(5_000L, SpeechEvent.Partial("halo")), ask = missing)

        assertEquals(DecisionStep.PassUnclear, heard.getOrNull()?.step)
        assertEquals(10_000L, heard.getOrNull()?.atMs)
    }

    @Test
    fun `the budget of the second answer starts after the ask clip`() {
        val times = ArrayDeque(listOf(0L, 9_000L, 10_500L, 10_600L, 19_000L, 20_700L))
        val stt = scripted(partial("halo"), partial("halo"), partial("halo"), partial("halo"))

        val heard = listenForDecision(ports(stt).copy(clock = { times.removeFirst() }), UnclearSetting.Pass)

        assertEquals(DecisionStep.PassUnclear, heard.getOrNull()?.step)
        assertEquals(20_700L, heard.getOrNull()?.atMs)
        assertEquals(4, stt.eventsRead)
    }

    @Test
    fun `reports a start failure and does not read`() {
        val failure = CallFilterError.SpeechToTextFailed("start", "no mic").left()
        val stt = ScriptedSpeechToTextPort(emptyList(), startResult = failure)

        assertEquals(failure, listen(stt))
        assertEquals(0, stt.eventsRead)
    }

    @Test
    fun `reports a read failure`() {
        val failure = CallFilterError.SpeechToTextFailed("read", "audio error").left()

        assertEquals(failure, listen(scripted(failure)))
    }

    @Test
    fun `reports a classifier failure`() {
        val failure = CallFilterError.InvalidModelFile("broken").left()
        val broken =
            object : CallerClassifierPort {
                override fun classify(text: String): Either<CallFilterError, CallerAssessment> = failure
            }

        assertEquals(failure, listenForDecision(ports(scripted(final("halo")), clf = broken), UnclearSetting.Pass))
    }

    @Test
    fun `reports a failure of the ask clip and mutes the uplink again`() {
        val failure = CallFilterError.GreetingStartFailed("media error")

        val result = listen(scripted(final("halo")), ask = LoggingAskClip(log, startResult = failure.left()))

        assertEquals(failure.left(), result)
        assertEquals(true, log.entries.contains("mute"))
    }

    @Test
    fun `reports a call that ended before the ask clip`() {
        val control = LoggingCallControl(log, liveChecks = 0)

        val result = listenForDecision(ports(scripted(final("halo")), control = control), UnclearSetting.Pass)

        assertEquals(CallFilterError.CallEnded.left(), result)
        assertEquals(false, log.entries.contains("ask-start"))
    }

    @Test
    fun `reports a failure to discard the heard text`() {
        val failure = CallFilterError.SpeechToTextFailed("discard", "recognizer closed").left()

        assertEquals(failure, listen(scripted(final("halo"), discard = failure)))
    }

    @Test
    fun `scripted port fails when the script is exhausted`() {
        assertEquals(
            CallFilterError.SpeechToTextFailed("read", "script exhausted").left(),
            listen(scripted()),
        )
    }

    @Test
    fun `each end step maps to a call decision`() {
        assertEquals(CallDecision.Drop(SalesCategory.Finance), DecisionStep.Drop(SalesCategory.Finance).toDecision())
        assertEquals(CallDecision.Pass(PassReason.Courier), DecisionStep.Pass(PassReason.Courier).toDecision())
        assertEquals(CallDecision.Pass(PassReason.Unclear), DecisionStep.PassUnclear.toDecision())
        assertEquals(CallDecision.Pass(PassReason.Unclear), DecisionStep.AskAgain.toDecision())
    }

    @Test
    fun `answers join with one space and skip blank parts`() {
        assertEquals("a b", joinAnswers("a", "b"))
        assertEquals("b", joinAnswers(" ", "b"))
        assertEquals("", joinAnswers("", " "))
    }

    @Test
    fun `the timing line has the fixed keys and no words`() {
        assertEquals(
            "decision_ms=120 early=true category=courier p=0.95",
            decisionTimingLine(120, true, assessmentOf(CallerCategory.Courier, 0.9512, 0.7)),
        )
        assertEquals(
            "decision_ms=0 early=false category=bank_fraud p=0.50",
            decisionTimingLine(0, false, assessmentOf(CallerCategory.BankFraud, 0.5, 0.1)),
        )
    }
}
