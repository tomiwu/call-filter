package io.github.tomiwu.callfilter.app.dialer

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

/** Edge: tells whether the user turned on the Call Filter accessibility service. */
fun Context.isCallAudioServiceEnabled(): Boolean =
    ComponentName(this, CallAudioAccessibilityService::class.java).flattenToString().let { wanted ->
        Settings.Secure
            .getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty()
            .split(':')
            .any { entry -> entry.equals(wanted, ignoreCase = true) }
    }

fun accessibilitySettingsIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
