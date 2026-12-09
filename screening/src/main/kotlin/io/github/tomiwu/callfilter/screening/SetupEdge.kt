package io.github.tomiwu.callfilter.screening

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * Edge: the host calls this from its main screen. It opens the first-run help screen once,
 * after the app became the default phone app. The system sheet for the role comes first and the help screen after it.
 */
fun showSetupOnFirstRun(activity: Activity): Unit =
    runOnceWhen(dialerRoleHeld(activity), PreferenceFlag(activity)) {
        activity.startActivity(Intent(activity, ScreeningSetupActivity::class.java))
    }

internal fun dialerRoleHeld(context: Context): Boolean =
    context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_DIALER)

internal fun dialerRoleRequestIntent(context: Context): Intent =
    context.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_DIALER)

internal fun appSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

private class PreferenceFlag(
    context: Context,
) : SetupFlag {
    private val preferences = context.getSharedPreferences("call_filter_setup", Context.MODE_PRIVATE)

    override fun isSet(): Boolean = preferences.getBoolean(SHOWN, false)

    override fun set() = preferences.edit().putBoolean(SHOWN, true).apply()

    private companion object {
        const val SHOWN = "first_run_shown"
    }
}
