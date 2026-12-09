package io.github.tomiwu.callfilter.core

import arrow.core.Either

/**
 * Edge port for the caller classifier (ADR 0008). It takes text only and never sees audio.
 * It returns a typed error and never throws.
 */
interface CallerClassifierPort {
    fun classify(text: String): Either<CallFilterError, CallerAssessment>
}
