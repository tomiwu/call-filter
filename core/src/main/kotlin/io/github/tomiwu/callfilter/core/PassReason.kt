package io.github.tomiwu.callfilter.core

/** Offline classifier label for calls that should stay connected. */
sealed interface PassReason {
    data object Courier : PassReason

    data object KnowsMe : PassReason

    data object NewNumber : PassReason
}
