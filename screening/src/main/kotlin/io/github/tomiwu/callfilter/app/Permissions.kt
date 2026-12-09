package io.github.tomiwu.callfilter.app

import android.content.Context
import android.content.pm.PackageManager

/** Edge: true when the user granted [permission] to the app. */
internal fun Context.permissionGranted(permission: String): Boolean =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
