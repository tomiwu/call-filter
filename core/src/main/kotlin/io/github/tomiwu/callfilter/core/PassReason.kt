package io.github.tomiwu.callfilter.core

/** Offline classifier label for calls that should stay connected. */
sealed interface PassReason {
    /** Short English words for the owner notice. */
    val label: String

    data object Courier : PassReason {
        override val label: String = "courier"
    }

    data object KnowsMe : PassReason {
        override val label: String = "knows me"
    }

    data object NewNumber : PassReason {
        override val label: String = "new number"
    }
}
