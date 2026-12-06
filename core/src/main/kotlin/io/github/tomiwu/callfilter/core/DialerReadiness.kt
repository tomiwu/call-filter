package io.github.tomiwu.callfilter.core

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
