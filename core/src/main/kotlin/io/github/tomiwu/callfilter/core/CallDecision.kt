package io.github.tomiwu.callfilter.core

/** What the app should do after it knows the caller kind and classifier result. */
sealed interface CallDecision {
    /** The edge command that carries out this decision. */
    val action: CallAction

    /** Let the call ring. Used for contacts only. */
    data object Ring : CallDecision {
        override val action: CallAction = CallAction.Ring
    }

    data class Drop(
        val category: SalesCategory,
    ) : CallDecision {
        override val action: CallAction get() = CallAction.Drop(category)
    }

    data class Pass(
        val reason: PassReason,
    ) : CallDecision {
        override val action: CallAction get() = CallAction.Pass(reason)
    }
}
