package io.github.tomiwu.callfilter.core

import arrow.core.Option
import arrow.core.none
import arrow.core.some

/** Result of the post-answer silence window before the greeting plays. */
sealed interface SilenceWindowOutcome {
    data object PlayGreeting : SilenceWindowOutcome

    data object DropObviousRobocall : SilenceWindowOutcome
}

fun SilenceWindowOutcome.hangUpIfRobocall(): Option<CallDecision> =
    when (this) {
        SilenceWindowOutcome.PlayGreeting -> none()
        SilenceWindowOutcome.DropObviousRobocall -> CallDecision.Drop(SalesCategory.AutoDialer).some()
    }
