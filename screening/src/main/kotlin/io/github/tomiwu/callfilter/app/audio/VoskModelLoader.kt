package io.github.tomiwu.callfilter.app.audio

import arrow.core.Either
import arrow.core.flatMap
import arrow.core.left
import arrow.core.right
import io.github.tomiwu.callfilter.app.foldNullable
import io.github.tomiwu.callfilter.app.ifPresent
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallFilterError
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService

/**
 * Loads one speech model per call, started with the greeting and consumed when listening opens.
 * [loadModel] does the load. For Vosk it reads the model files from the app assets.
 */
class VoskModelLoader<M : AutoCloseable>(
    private val loadModel: () -> M,
    private val loadExecutor: ExecutorService,
) {
    private var modelFuture: CompletableFuture<Either<CallFilterError, M>>? = null

    fun begin(): Either<CallFilterError, Unit> =
        Unit.right().also {
            discard()
            logStep("stt", "model load started with the greeting")
            modelFuture = CompletableFuture.supplyAsync({ loadModelSync() }, loadExecutor)
        }

    fun takeModel(): Either<CallFilterError, M> = takePending().foldNullable({ loadModelSync() }, ::awaitModel)

    fun discard() = takePending().ifPresent(::dispose)

    private fun takePending(): CompletableFuture<Either<CallFilterError, M>>? = modelFuture.also { modelFuture = null }

    private fun awaitModel(pending: CompletableFuture<Either<CallFilterError, M>>): Either<CallFilterError, M> =
        sttCatching("model") { pending.get() }.flatMap { loaded -> loaded }

    private fun dispose(future: CompletableFuture<Either<CallFilterError, M>>) {
        if (future.isDone) closeLoaded(future) else future.cancel(true)
    }

    private fun closeLoaded(future: CompletableFuture<Either<CallFilterError, M>>) {
        awaitModel(future).onRight { model -> model.close() }
    }

    private fun loadModelSync(): Either<CallFilterError, M> = sttCatching("model", loadModel)
}

/**
 * Runs [block] and reports any failure as a value. Class name only.
 * Arrow does not catch LinkageError, for example UnsatisfiedLinkError from a missing native library.
 */
internal fun <A> sttCatching(
    stage: String,
    block: () -> A,
): Either<CallFilterError, A> =
    (
        try {
            Either.catch(block)
        } catch (cause: LinkageError) {
            cause.left()
        }
    ).mapLeft { cause -> CallFilterError.SpeechToTextFailed(stage, cause.javaClass.simpleName) }
