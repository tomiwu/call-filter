package io.github.tomiwu.callfilter.core

/** What the app should do after it knows the caller kind and classifier result. */
sealed interface CallDecision {
    /** Let the call ring. Used for contacts only. */
    data object Ring : CallDecision

    data class Drop(
        val category: SalesCategory,
    ) : CallDecision

    data class Pass(
        val reason: PassReason,
    ) : CallDecision
}
