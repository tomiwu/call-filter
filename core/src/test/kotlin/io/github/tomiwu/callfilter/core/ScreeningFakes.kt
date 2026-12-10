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

/**
 * Records the order of the edge calls and tracks the audio state: the route and the uplink mute.
 * After the greeting started, every call that leaves the uplink live on the speaker is a [leaks] entry.
 */
class LoggingCallControl(
    private val log: CallLog,
    private val liveChecks: Int = Int.MAX_VALUE,
) : CallControlPort {
    private var checks = 0

    override fun callConnected(): Boolean = connected

    var connected: Boolean = true

    var muted: Boolean = false
        private set

    var onSpeaker: Boolean = false
        private set

    var ended: Boolean = false
        private set

    /** The steps after which an open microphone sat on the loudspeaker once the greeting had started. */
    val leaks = mutableListOf<String>()

    override fun callLive(): Boolean =
        (checks++ < liveChecks).also { live ->
            if (!live) log.add("ended")
            audit("callLive")
        }

    private fun openMicOnSpeaker(): Boolean = !muted && onSpeaker

    private fun audit(step: String) {
        if (!ended && openMicOnSpeaker() && log.entries.contains("greeting-start")) leaks.add(step)
    }

    override fun answerAudioOnly() = log.add("answer")

    override fun routeToSpeaker() {
        onSpeaker = true
        log.add("speaker")
        audit("speaker")
    }

    override fun muteUplink() {
        muted = true
        log.add("mute")
        audit("mute")
    }

    override fun releaseToOwner() {
        muted = false
        onSpeaker = false
        log.add("release")
        audit("release")
    }

    override fun hangUp() {
        ended = true
        log.add("hangUp")
    }

    override fun abortScreening() {
        muted = true
        ended = true
        log.add("abort")
    }

    override fun handOverToOwner() {
        muted = false
        onSpeaker = false
        log.add("hand-over")
        audit("hand-over")
    }

    override fun noteRoute(stage: String) {
        log.add("route:$stage")
        audit("noteRoute")
    }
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
