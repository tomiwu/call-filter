// SPDX-License-Identifier: GPL-3.0-only
package org.fossify.phone.extensions

import android.content.Intent
import android.net.Uri
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.isDefaultDialer
import org.fossify.commons.extensions.launchActivityIntent
import org.fossify.commons.helpers.PERMISSION_CALL_PHONE
import org.fossify.phone.BuildConfig
import org.fossify.phone.activities.DialerActivity

internal data class CallComponent(val packageName: String, val className: String)

// No Android types, so a JVM unit test can check it. Commons launchCallIntent hard-codes org.fossify.phone (issue #105).
internal data class CallIntentSpec(val action: String, val number: String, val component: CallComponent?)

internal fun callIntentSpec(
    recipient: String,
    canCall: Boolean,
    isDefaultDialer: Boolean,
    applicationId: String = BuildConfig.APPLICATION_ID
) = CallIntentSpec(
    action = if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL,
    number = recipient,
    component = if (isDefaultDialer) CallComponent(applicationId, DialerActivity::class.java.name) else null
)

fun BaseSimpleActivity.placeCall(recipient: String, handle: PhoneAccountHandle? = null) {
    handlePermission(PERMISSION_CALL_PHONE) { canCall ->
        val spec = callIntentSpec(recipient, canCall, isDefaultDialer())
        launchActivityIntent(Intent(spec.action).apply {
            data = Uri.fromParts("tel", spec.number, null)
            if (handle != null) putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
            spec.component?.let { setClassName(it.packageName, it.className) }
        })
    }
}
