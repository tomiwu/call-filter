package io.github.tomiwu.callfilter.core

/** What the dialer hands to Telecom: an E.164 number, a short number such as an emergency number, or a service code. */
data class DialString(
    val value: String,
)
