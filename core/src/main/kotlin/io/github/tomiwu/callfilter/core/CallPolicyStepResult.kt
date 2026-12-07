package io.github.tomiwu.callfilter.core

import arrow.core.Option

/** State after a call policy transition and an optional next action for the edge. */
data class CallPolicyStepResult(
    val state: CallPolicyState,
    val action: Option<CallAction>,
)
