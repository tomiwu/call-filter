package io.github.tomiwu.callfilter.core

/** Offline classifier label for calls that should be dropped. */
sealed interface SalesCategory {
    data object Marketing : SalesCategory

    data object Finance : SalesCategory

    data object Sales : SalesCategory

    /** Obvious auto-dialer detected before the greeting wait finished. */
    data object AutoDialer : SalesCategory
}
