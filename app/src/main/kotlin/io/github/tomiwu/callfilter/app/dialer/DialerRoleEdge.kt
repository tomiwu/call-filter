package io.github.tomiwu.callfilter.app.dialer

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent

fun Activity.isDefaultDialerRoleHeld(): Boolean =
    getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_DIALER)

fun Activity.defaultDialerRoleRequestIntent(): Intent? =
    getSystemService(RoleManager::class.java)
        .takeIf { it.isRoleAvailable(RoleManager.ROLE_DIALER) }
        ?.createRequestRoleIntent(RoleManager.ROLE_DIALER)
