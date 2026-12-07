package io.github.tomiwu.callfilter.core

/** Next edge command from the call policy orchestrator. */
sealed interface CallAction {
    data object Ring : CallAction

    data object Answer : CallAction

    data object PlayGreeting : CallAction

    data object Listen : CallAction

    data class Drop(
        val category: SalesCategory,
    ) : CallAction

    data class Pass(
        val reason: PassReason,
    ) : CallAction
}
