package io.github.tomiwu.callfilter.core

/** Offline classifier label for calls that should be dropped. */
sealed interface SalesCategory {
    /** Short English words for the owner notice and the host screen. */
    val label: String

    data object Marketing : SalesCategory {
        override val label: String = "marketing"
    }

    data object Finance : SalesCategory {
        override val label: String = "finance"
    }

    data object Sales : SalesCategory {
        override val label: String = "sales"
    }

    /** Obvious auto-dialer detected before the greeting wait finished. */
    data object AutoDialer : SalesCategory {
        override val label: String = "auto-dialer"
    }
}
