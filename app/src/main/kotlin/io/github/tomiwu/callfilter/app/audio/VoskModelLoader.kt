package io.github.tomiwu.callfilter.app.audio

import android.content.Context
import arrow.core.Either
import arrow.core.flatMap
import arrow.core.left
import arrow.core.right
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallFilterError
import org.vosk.Model
import org.vosk.android.StorageService
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService

/** Loads one Vosk model per call, started with the greeting and consumed when listening opens. */
class VoskModelLoader(
    private val context: Context,
    private val modelAsset: String,
    private val modelTargetDir: String,
    private val loadExecutor: ExecutorService,
) {
    private var modelFuture: CompletableFuture<Either<CallFilterError, Model>>? = null

    fun begin(): Either<CallFilterError, Unit> =
        Unit.right().also {
            discard()
            modelFuture =
                CompletableFuture.supplyAsync({ loadModelSync() }, loadExecutor).also {
                    logStep("stt", "model load started with the greeting")
                }
        }

    fun takeModel(): Either<CallFilterError, Model> =
        modelFuture.also { modelFuture = null }?.let { pending ->
            sttCatching("model") { pending.get() }.flatMap { loaded -> loaded }
        } ?: loadModelSync()

    fun discard() {
        val future = modelFuture
        modelFuture = null
        when {
            future == null -> {
                Unit
            }

            !future.isDone -> {
                future.cancel(true)
            }

            else -> {
                sttCatching("model") { future.get() }
                    .flatMap { loaded -> loaded }
                    .fold({ _ -> Unit }, { model -> model.close() })
            }
        }
    }

    private fun loadModelSync(): Either<CallFilterError, Model> =
        sttCatching("model") { Model(StorageService.sync(context, modelAsset, modelTargetDir)) }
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
