package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right

/** Live speech-to-text for one call. Text only; no audio buffer or recording. */
data class Transcript(
    val text: String,
)

/** Builds a [Transcript] from classifier input, or [CallFilterError.InvalidTranscript]. */
fun transcript(raw: String): Either<CallFilterError, Transcript> =
    when (val trimmed = raw.trim()) {
        "" -> CallFilterError.InvalidTranscript("empty").left()
        else -> Transcript(trimmed).right()
    }
