package io.github.tomiwu.callfilter.app.dialer

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import io.github.tomiwu.callfilter.app.foldNullable

/** Edge: tells whether the user turned on the Call Filter accessibility service. */
fun Context.isCallAudioServiceEnabled(): Boolean =
    isServiceListed(
        Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
        ComponentName(this, CallAudioAccessibilityService::class.java).flattenToString(),
    )

/** True when the colon-separated [setting] lists [wanted]. Letter case does not matter. A missing setting is off. */
fun isServiceListed(
    setting: String?,
    wanted: String,
): Boolean = setting.foldNullable({ false }) { text -> text.lowercase().split(':').contains(wanted.lowercase()) }

fun accessibilitySettingsIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
