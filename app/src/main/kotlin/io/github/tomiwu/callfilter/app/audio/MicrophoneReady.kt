package io.github.tomiwu.callfilter.app.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import arrow.core.Either
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.MicrophoneReadyPort

private const val OPEN_ATTEMPTS = 10
private const val OPEN_PAUSE_MS = 250L

/**
 * Edge: opens the call microphone before the answer and keeps it for the whole call.
 * A new capture start fails once the call is active (S9, Android 17), so this must happen while the call rings.
 * It retries for about 2.5 s. When it never works, the flow does not answer and the call keeps ringing.
 */
class MicrophoneReady(
    private val context: Context,
    private val microphone: SharedMicrophone,
) : MicrophoneReadyPort {
    override fun check(): Either<CallFilterError, Unit> =
        when {
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED -> {
                Either.Left(CallFilterError.MicrophoneUnavailable("permission missing"))
            }

            else -> {
                openWithRetry(OPEN_ATTEMPTS, OPEN_PAUSE_MS, Thread::sleep, microphone::open)
                    .also { result ->
                        logStep("mic-ready", if (result.isRight()) "open before the answer" else "not available")
                    }
            }
        }
}

/** Runs [open] up to [attempts] times with [pauseMs] between tries. The last failure is the result. */
fun openWithRetry(
    attempts: Int,
    pauseMs: Long,
    sleep: (Long) -> Unit,
    open: () -> Unit,
): Either<CallFilterError, Unit> =
    Either
        .catch { open() }
        .fold(
            { cause ->
                when {
                    attempts > 1 -> {
                        sleep(pauseMs)
                        openWithRetry(attempts - 1, pauseMs, sleep, open)
                    }

                    else -> {
                        Either.Left(CallFilterError.MicrophoneUnavailable("open failed: ${cause.javaClass.simpleName}"))
                    }
                }
            },
            { Either.Right(Unit) },
        )

/** Reads until the count is above zero, at most [attempts] times. A stopped record returns 0 at once. */
fun readWithRetry(
    attempts: Int,
    pauseMs: Long,
    sleep: (Long) -> Unit,
    read: () -> Int,
): Int =
    read().let { count ->
        if (count > 0 || attempts <= 1) {
            count
        } else {
            sleep(pauseMs)
            readWithRetry(attempts - 1, pauseMs, sleep, read)
        }
    }
