package io.github.tomiwu.callfilter.core

/** What the app should do after it knows the caller kind and classifier result. */
sealed interface CallDecision {
    /** Let the call ring. Used for contacts only. */
    data object Ring : CallDecision

    /** Hang up without notifying the owner. */
    data class Drop(
        val category: SalesCategory,
    ) : CallDecision

    /** Keep the call and notify the owner (for example via Telegram). */
    data class Pass(
        val reason: PassReason,
    ) : CallDecision
}
