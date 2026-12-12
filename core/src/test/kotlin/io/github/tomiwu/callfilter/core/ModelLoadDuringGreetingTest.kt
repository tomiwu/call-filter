package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Issue #76: the Vosk model must load after answer, while the greeting plays, before listen starts. */
class ModelLoadDuringGreetingTest {
    private val inventedUnknown = PhoneNumber("+48111000003")
    private val contacts = InMemoryContactsPort(emptySet())
    private val log = CallLog()
    private val enoughSilence =
        listOf(PostAnswerTimingEvent.Silence(1_000L).right(), PostAnswerTimingEvent.Silence(1_000L).right())
    private val clockState = ClockState()
    private val clock = ElapsedClockPort { clockState.nowMs }

    @Test
    fun `model preload starts right after answer and listening starts right after the greeting`() {
        val stt = ScriptedSpeechToTextPort(listOf(heard("kurier z paczką")))
        val result =
            screenIncomingCall(
                inventedUnknown,
                contacts,
                DEFAULT_REQUIRED_SILENCE_MS,
                ScreeningPorts(
                    LoggingCallControl(log),
                    ScriptedTimingPort(log, enoughSilence),
                    LoggingGreetingPlayer(log),
                    LoggingMicrophone(log),
                    LoggingSpeechToText(log, stt),
                    LoggingNotifier(log, RecordingTelegramNotifier()),
                    clock,
                    flowClassifier(),
                    LoggingAskClip(log),
                    { },
                    LoggingPassThrough(log),
                ),
            ).map { it.decision }

        assertEquals(CallDecision.Pass(PassReason.Courier).right(), result)
        assertEquals(1, stt.preloadCalls)
        assertEquals(log.entries.indexOf("stt-preload"), log.entries.indexOf("answer") + 1)
        assertTrue(log.entries.indexOf("stt-preload") < log.entries.indexOf("greeting-start"))
        assertTrue(log.entries.indexOf("greeting-done") < log.entries.indexOf("stt-start"))
    }

    @Test
    fun `listening starts only after the model load budget when the greeting uses the fake clock`() {
        val modelLoadMs = 2_000L
        val greetingMs = 5_000L
        clockState.nowMs = 0L
        val stt = ClockedModelSpeechToText(log, clock, modelLoadMs)

        val result =
            screenIncomingCall(
                inventedUnknown,
                contacts,
                DEFAULT_REQUIRED_SILENCE_MS,
                ScreeningPorts(
                    LoggingCallControl(log),
                    ScriptedTimingPort(log, enoughSilence),
                    ClockedGreetingPlayer(log, clockState, clock, greetingMs),
                    LoggingMicrophone(log),
                    stt,
                    LoggingNotifier(log, RecordingTelegramNotifier()),
                    clock,
                    flowClassifier(),
                    LoggingAskClip(log),
                    { },
                    LoggingPassThrough(log),
                ),
            ).map { it.decision }

        assertEquals(CallDecision.Pass(PassReason.Courier).right(), result)
        assertEquals(greetingMs, stt.listenStartedAtMs)
        assertTrue(stt.listenStartedAtMs - stt.preloadStartedAtMs >= modelLoadMs)
    }

    private fun heard(text: String): Either<CallFilterError, SpeechEvent> = SpeechEvent.Final(text).right()

    private class ClockState {
        var nowMs: Long = 0L
    }

    private class ClockedGreetingPlayer(
        private val log: CallLog,
        private val clockState: ClockState,
        private val clock: ElapsedClockPort,
        private val durationMs: Long,
    ) : GreetingPlayerPort {
        private var startedAtMs: Long = 0L

        override fun check(): Either<CallFilterError, Unit> {
            log.add("greeting-check")
            return Unit.right()
        }

        override fun start(): Either<CallFilterError, Unit> {
            startedAtMs = clock.nowMs()
            log.add("greeting-start")
            return Unit.right()
        }

        override fun awaitFinished(): Either<CallFilterError, Unit> {
            clockState.nowMs = startedAtMs + durationMs
            log.add("greeting-done")
            return Unit.right()
        }
    }

    private class ClockedModelSpeechToText(
        private val log: CallLog,
        private val clock: ElapsedClockPort,
        private val modelLoadMs: Long,
    ) : SpeechToTextPort {
        var preloadStartedAtMs: Long = -1L
            private set
        var listenStartedAtMs: Long = -1L
            private set

        override fun preloadModel(): Either<CallFilterError, Unit> {
            preloadStartedAtMs = clock.nowMs()
            log.add("stt-preload")
            return Unit.right()
        }

        override fun start(): Either<CallFilterError, Unit> {
            val readyAt = preloadStartedAtMs + modelLoadMs
            return when {
                preloadStartedAtMs < 0L -> {
                    CallFilterError.SpeechToTextFailed("start", "preload missing").left()
                }

                clock.nowMs() < readyAt -> {
                    CallFilterError.SpeechToTextFailed("start", "model not ready on the fake clock").left()
                }

                else -> {
                    listenStartedAtMs = clock.nowMs()
                    log.add("stt-start")
                    Unit.right()
                }
            }
        }

        override fun nextEvent(): Either<CallFilterError, SpeechEvent> = SpeechEvent.Final("kurier z paczką").right()

        override fun discardHeard(): Either<CallFilterError, Unit> = Unit.right()

        override fun stop(): Either<CallFilterError, Unit> {
            log.add("stt-stop")
            return Unit.right()
        }
    }
}
