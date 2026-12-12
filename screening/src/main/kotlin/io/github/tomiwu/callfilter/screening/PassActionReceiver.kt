package io.github.tomiwu.callfilter.screening

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import arrow.core.Option
import io.github.tomiwu.callfilter.core.PassEvent

internal const val ACTION_PASS_ANSWER = "io.github.tomiwu.callfilter.PASS_ANSWER"
internal const val ACTION_PASS_DECLINE = "io.github.tomiwu.callfilter.PASS_DECLINE"

private val PASS_ACTIONS: Map<String, PassEvent> =
    mapOf(
        ACTION_PASS_ANSWER to PassEvent.UserAnswered,
        ACTION_PASS_DECLINE to PassEvent.UserDeclined,
    )

/** The event of a button action, or none for an action that this app does not send. */
internal fun passEventOf(action: String?): Option<PassEvent> =
    Option.fromNullable(action).flatMap { name -> Option.fromNullable(PASS_ACTIONS[name]) }

/** Sends the event of [action] to the call that rings. An unknown action does nothing. */
internal fun dispatchPassAction(action: String?) {
    passEventOf(action).onSome(PassRegistry::dispatch)
}

/** Edge: the Answer and Decline buttons of the call notification. It has no branch of its own. */
class PassActionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        dispatchPassAction(intent.action)
    }
}
