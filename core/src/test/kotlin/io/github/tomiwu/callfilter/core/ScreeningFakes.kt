package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right

/** Shared in-memory log so a test can assert the order of edge calls. */
class CallLog {
    private val lines = mutableListOf<String>()
    val entries: List<String> get() = lines.toList()

    fun add(line: String) {
        lines.add(line)
    }
}

class LoggingCallControl(
    private val log: CallLog,
    private val liveChecks: Int = Int.MAX_VALUE,
) : CallControlPort {
    private var checks = 0

    override fun callConnected(): Boolean = connected

    var connected: Boolean = true

    override fun callLive(): Boolean = (checks++ < liveChecks).also { live -> if (!live) log.add("ended") }

    override fun answerAudioOnly() = log.add("answer")

    override fun routeToSpeaker() = log.add("speaker")

    override fun hangUp() = log.add("hangUp")

    override fun abortScreening() = log.add("abort")

    override fun handOverToOwner() = log.add("hand-over")

    override fun noteRoute(stage: String) = log.add("route:$stage")
}

class LoggingMicrophone(
    private val log: CallLog,
    private val result: Either<CallFilterError, Unit> = Unit.right(),
) : MicrophoneReadyPort {
    override fun check(): Either<CallFilterError, Unit> {
        log.add("mic-check")
        return result
    }
}

class ScriptedTimingPort(
    private val log: CallLog,
    script: List<Either<CallFilterError, PostAnswerTimingEvent>>,
) : PostAnswerTimingPort {
    private val remaining = ArrayDeque(script)

    override fun nextEvent(): Either<CallFilterError, PostAnswerTimingEvent> {
        log.add("timing")
        return remaining.removeFirstOrNull()
            ?: CallFilterError.InvalidSilenceWindow("timing script exhausted").left()
    }
}

class LoggingGreetingPlayer(
    private val log: CallLog,
    private val startResult: Either<CallFilterError, Unit> = Unit.right(),
    private val checkResult: Either<CallFilterError, Unit> = Unit.right(),
) : GreetingPlayerPort {
    override fun check(): Either<CallFilterError, Unit> {
        log.add("greeting-check")
        return checkResult
    }

    override fun start(): Either<CallFilterError, Unit> {
        log.add("greeting-start")
        return startResult
    }

    override fun awaitFinished(): Either<CallFilterError, Unit> {
        log.add("greeting-done")
        return Unit.right()
    }
}

class LoggingSpeechToText(
    private val log: CallLog,
    private val inner: ScriptedSpeechToTextPort,
) : SpeechToTextPort {
    override fun preloadModel(): Either<CallFilterError, Unit> = inner.preloadModel().also { log.add("stt-preload") }

    override fun start(): Either<CallFilterError, Unit> = inner.start().also { log.add("stt-start") }

    override fun nextEvent(): Either<CallFilterError, OfflineClassifierEvent> = inner.nextEvent()

    override fun stop(): Either<CallFilterError, Unit> = inner.stop().also { log.add("stt-stop") }
}

class LoggingNotifier(
    private val log: CallLog,
    private val inner: RecordingTelegramNotifier,
) : TelegramNotifierPort {
    override fun send(text: String): Either<CallFilterError, Unit> = inner.send(text).also { log.add("telegram") }
}
