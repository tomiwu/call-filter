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

    data object ClinicOrOffice : PassReason {
        override val label: String = "clinic or office"
    }

    /** The class "other" after the ask: the caller stays unknown and the call passes. */
    data object Other : PassReason {
        override val label: String = "other"
    }

    /** The caller stayed unclear after the ask. The setting "Unclear calls" is Pass, so the call passes. */
    data object Unclear : PassReason {
        override val label: String = "unclear"
    }
}
