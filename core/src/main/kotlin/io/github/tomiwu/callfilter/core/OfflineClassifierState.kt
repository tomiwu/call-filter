package io.github.tomiwu.callfilter.core

import arrow.core.Option
import arrow.core.none
import arrow.core.some

/** Scripted offline classifier state after the greeting plays. */
sealed interface OfflineClassifierState {
    data object Listening : OfflineClassifierState

    data class Decided(
        val decision: CallDecision,
    ) : OfflineClassifierState
}

fun OfflineClassifierState.callDecision(): Option<CallDecision> =
    when (this) {
        OfflineClassifierState.Listening -> none()
        is OfflineClassifierState.Decided -> decision.some()
    }
