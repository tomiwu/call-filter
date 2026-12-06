package io.github.tomiwu.callfilter.app.dialer

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent

/** Edge: Android RoleManager for ROLE_DIALER (API 29+). */
fun Activity.isDefaultDialerRoleHeld(): Boolean =
    getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_DIALER)

fun Activity.defaultDialerRoleRequestIntent(): Intent? =
    getSystemService(RoleManager::class.java).let { roleManager ->
        if (roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
            roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER)
        } else {
            null
        }
    }
