package io.github.tomiwu.callfilter.app.dialer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.tomiwu.callfilter.core.callButtonOf

/** Edge: receives a tap on a call notification action and runs it on the current call. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        callButtonOf(intent.getStringExtra(EXTRA_BUTTON).orEmpty()).onSome { button -> InCallActions.press(button) }
    }

    companion object {
        const val EXTRA_BUTTON = "io.github.tomiwu.callfilter.BUTTON"
    }
}
