package io.github.tomiwu.callfilter.app

import android.util.Log

/** Logcat tag for every state change. Read it with: adb logcat -s CallFilter:V */
const val CALL_FILTER_TAG = "CallFilter"

/**
 * Edge: one log line per state change. [detail] holds facts such as a state name or a count.
 * It never holds a phone number, a transcript, a token, or audio.
 */
fun logStep(
    stage: String,
    detail: String,
) {
    Log.i(CALL_FILTER_TAG, "$stage: $detail")
}

fun logWarn(
    stage: String,
    detail: String,
) {
    Log.w(CALL_FILTER_TAG, "$stage: $detail")
}
