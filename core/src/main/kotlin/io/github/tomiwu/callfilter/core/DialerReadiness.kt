package io.github.tomiwu.callfilter.core

/** Whether the app can screen calls. Issue #8: role only, no call handling yet. */
sealed interface DialerReadiness {
    data object Ready : DialerReadiness

    data object NotDefaultDialer : DialerReadiness
}

fun dialerReadiness(isDefaultDialer: Boolean): DialerReadiness =
    if (isDefaultDialer) {
        DialerReadiness.Ready
    } else {
        DialerReadiness.NotDefaultDialer
    }
