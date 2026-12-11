package io.github.tomiwu.callfilter.core

import java.util.Locale

/** Edge port for the timing log of one decision. The line holds no words of the caller. */
fun interface TimingLogPort {
    fun line(text: String)
}

/**
 * The timing line of one decision: `decision_ms=<n> early=<true|false> category=<key> p=<0.xx>`.
 * [decisionMs] runs from the final result (or the early partial result) to the action call.
 */
fun decisionTimingLine(
    decisionMs: Long,
    early: Boolean,
    assessment: CallerAssessment,
): String =
    "decision_ms=$decisionMs early=$early category=${assessment.category.key} " +
        "p=${"%.2f".format(Locale.ROOT, assessment.confidence)}"
