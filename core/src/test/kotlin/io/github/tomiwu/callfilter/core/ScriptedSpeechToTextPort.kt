package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right

/** Fake STT for tests and CI. It replays a script and loads no model. */
class ScriptedSpeechToTextPort(
    script: List<Either<CallFilterError, SpeechEvent>>,
    private val startResult: Either<CallFilterError, Unit> = Unit.right(),
    private val stopResult: Either<CallFilterError, Unit> = Unit.right(),
    private val discardResult: Either<CallFilterError, Unit> = Unit.right(),
) : SpeechToTextPort {
    private val remaining = ArrayDeque(script)
    var startCalls = 0
        private set
    var stopCalls = 0
        private set
    var eventsRead = 0
        private set
    var preloadCalls = 0
        private set
    var discardCalls = 0
        private set

    override fun preloadModel(): Either<CallFilterError, Unit> {
        preloadCalls += 1
        return Unit.right()
    }

    override fun start(): Either<CallFilterError, Unit> {
        startCalls += 1
        return startResult
    }

    override fun nextEvent(): Either<CallFilterError, SpeechEvent> {
        eventsRead += 1
        return remaining.removeFirstOrNull()
            ?: CallFilterError.SpeechToTextFailed("read", "script exhausted").left()
    }

    override fun discardHeard(): Either<CallFilterError, Unit> {
        discardCalls += 1
        return discardResult
    }

    override fun stop(): Either<CallFilterError, Unit> {
        stopCalls += 1
        return stopResult
    }
}
