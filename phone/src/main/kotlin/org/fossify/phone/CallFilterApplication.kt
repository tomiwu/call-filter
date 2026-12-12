// SPDX-License-Identifier: GPL-3.0-only
package org.fossify.phone

import android.util.Log
import io.github.tomiwu.callfilter.screening.ScreeningConfig
import io.github.tomiwu.callfilter.screening.ScreeningHost
import io.github.tomiwu.callfilter.screening.TelecomActions
import org.fossify.commons.FossifyApp
import org.fossify.phone.activities.CallActivity
import org.fossify.phone.helpers.AudioEndpoints
import org.fossify.phone.helpers.CallManager
import org.fossify.phone.helpers.CallNotificationManager
import org.fossify.phone.helpers.silenceCommonsAppChecks

/** Extends the upstream app. Holds the last-resort guard (class name only) and installs the screening engine. */
class CallFilterApplication : FossifyApp(), TelecomActions {
    override fun onCreate() {
        super.onCreate()
        silenceCommonsAppChecks() // issue #106
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, cause ->
            Log.e("CallFilter", "Unexpected failure: ${cause.javaClass.name}")
            previous?.uncaughtException(thread, cause)
        }
        val config = ScreeningConfig(BuildConfig.DEBUG, BuildConfig.TELEGRAM_BOT_TOKEN, BuildConfig.TELEGRAM_CHAT_ID)
        ScreeningHost.install(this, config, this, CallActivity::getStartIntent) { openCall() }
    }

    override fun setMuted(muted: Boolean) { CallManager.inCallService?.setMuted(muted) }

    override fun setAudioRoute(route: Int) = AudioEndpoints.route(CallManager.inCallService, route)

    /** A call that passed stays up: show the notification and the normal in-call screen. */
    private fun openCall() = CallManager.inCallService?.let { service ->
        CallNotificationManager(service).setupNotification()
        runCatching { service.startActivity(CallActivity.getStartIntent(service)) }
    }
}
