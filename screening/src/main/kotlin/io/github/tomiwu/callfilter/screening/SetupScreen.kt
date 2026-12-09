package io.github.tomiwu.callfilter.screening

import android.content.pm.PackageManager
import android.view.View

/** What one step of the setup screen shows: a status text, and the button only while the step is open. */
internal data class StepView(
    val statusRes: Int,
    val showButton: Boolean,
)

internal fun stepView(
    done: Boolean,
    doneRes: Int,
    openRes: Int,
): StepView = StepView(if (done) doneRes else openRes, !done)

internal fun visibilityOf(show: Boolean): Int = if (show) View.VISIBLE else View.GONE

/** True for the result of `checkSelfPermission` when the user granted the permission. */
internal fun isGranted(checkResult: Int): Boolean = checkResult == PackageManager.PERMISSION_GRANTED

/** True when every name in [names] is granted. */
internal fun allGranted(
    names: List<String>,
    granted: (String) -> Boolean,
): Boolean = names.all(granted)

/** A flag that survives a restart. A fake takes its place in a unit test. */
internal interface SetupFlag {
    fun isSet(): Boolean

    fun set()
}

/**
 * Runs [action] once, when [ready] is true and the flag is not set. It sets the flag first.
 * A call with [ready] false does nothing and keeps the flag, so the action can run later.
 */
internal fun runOnceWhen(
    ready: Boolean,
    flag: SetupFlag,
    action: () -> Unit,
) {
    if (ready && !flag.isSet()) {
        flag.set()
        action()
    }
}
