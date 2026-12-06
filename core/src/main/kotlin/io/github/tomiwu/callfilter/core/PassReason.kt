package io.github.tomiwu.callfilter.core

/** Offline classifier label for calls that should stay connected. */
sealed interface PassReason {
    data object Courier : PassReason

    /** Caller says they know the owner (for example from work). */
    data object KnowsMe : PassReason

    /** Caller claims a new number for someone the owner knows. */
    data object NewNumber : PassReason
}
