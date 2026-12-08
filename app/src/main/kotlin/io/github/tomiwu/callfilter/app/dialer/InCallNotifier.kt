package io.github.tomiwu.callfilter.app.dialer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.telecom.InCallService
import androidx.annotation.RequiresApi
import arrow.core.Option
import arrow.core.getOrElse
import io.github.tomiwu.callfilter.R
import io.github.tomiwu.callfilter.app.InCallActivity
import io.github.tomiwu.callfilter.app.actionLabel
import io.github.tomiwu.callfilter.app.logWarn
import io.github.tomiwu.callfilter.app.stateLabel
import io.github.tomiwu.callfilter.core.CallButton
import io.github.tomiwu.callfilter.core.CallPhase
import io.github.tomiwu.callfilter.core.TrackedCall
import io.github.tomiwu.callfilter.core.catching
import io.github.tomiwu.callfilter.core.notificationButtons
import io.github.tomiwu.callfilter.core.title
import io.github.tomiwu.callfilter.core.usesFullScreenIntent

/**
 * Edge: shows the call notification in the channel "Calls".
 * A ringing call has a full-screen intent to the in-call screen, with Answer and Decline.
 * An active call is a foreground notification with Hang up.
 * API 31 and later use [Notification.CallStyle]. Older versions use a plain notification with actions.
 */
class InCallNotifier(
    private val service: InCallService,
) {
    private val manager: NotificationManager = service.getSystemService(NotificationManager::class.java)

    init {
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                service.getString(R.string.channel_calls),
                NotificationManager.IMPORTANCE_HIGH,
            )
        // The service plays the ringtone (IncomingRinger). The channel stays silent.
        channel.setSound(null, null)
        channel.enableVibration(false)
        manager.createNotificationChannel(channel)
    }

    /** Shows the notification for the current call, or removes it when there is none. */
    fun update(current: Option<TrackedCall>) {
        current.fold({ clear() }, { call -> show(call) })
    }

    fun clear() {
        catching("notification clear") {
            service.stopForeground(Service.STOP_FOREGROUND_REMOVE)
            manager.cancel(NOTIFICATION_ID)
        }.onLeft { logWarn("notification", "clear failed") }
    }

    private fun show(call: TrackedCall) {
        catching("notification show") {
            val notification = build(call)
            when (call.phase) {
                CallPhase.Ringing -> manager.notify(NOTIFICATION_ID, notification)
                CallPhase.Ongoing -> service.startForeground(NOTIFICATION_ID, notification, FOREGROUND_TYPE)
            }
        }.onLeft { logWarn("notification", "show failed") }
    }

    private fun build(call: TrackedCall): Notification =
        call.title().getOrElse { service.getString(R.string.in_call_unknown_caller) }.let { title ->
            val base = baseBuilder(call, title)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                callStyle(base, call.phase, title).build()
            } else {
                plainActions(base, call.phase).build()
            }
        }

    private fun baseBuilder(
        call: TrackedCall,
        title: String,
    ): Notification.Builder =
        Notification
            .Builder(service, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentTitle(title)
            .setContentText(service.getString(stateLabel(call.phase)))
            .setContentIntent(openScreenIntent())
            .also { builder ->
                if (usesFullScreenIntent(call.phase)) builder.setFullScreenIntent(openScreenIntent(), true)
                if (call.connectedAtMs > 0) builder.setWhen(call.connectedAtMs).setUsesChronometer(true)
            }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun callStyle(
        builder: Notification.Builder,
        phase: CallPhase,
        title: String,
    ): Notification.Builder =
        Person.Builder().setName(title).setImportant(true).build().let { person ->
            builder.setStyle(
                when (phase) {
                    CallPhase.Ringing -> {
                        Notification.CallStyle.forIncomingCall(
                            person,
                            actionIntent(CallButton.Decline),
                            actionIntent(CallButton.Answer),
                        )
                    }

                    CallPhase.Ongoing -> {
                        Notification.CallStyle.forOngoingCall(person, actionIntent(CallButton.HangUp))
                    }
                },
            )
        }

    private fun plainActions(
        builder: Notification.Builder,
        phase: CallPhase,
    ): Notification.Builder =
        notificationButtons(phase).fold(builder) { current, button ->
            current.addAction(
                Notification.Action
                    .Builder(
                        Icon.createWithResource(service, R.drawable.ic_launcher),
                        service.getString(actionLabel(button)),
                        actionIntent(button),
                    ).build(),
            )
        }

    private fun actionIntent(button: CallButton): PendingIntent =
        PendingIntent.getBroadcast(
            service,
            button.ordinal,
            Intent(service, CallActionReceiver::class.java)
                .setAction(ACTION_PREFIX + button.logName)
                .putExtra(CallActionReceiver.EXTRA_BUTTON, button.logName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun openScreenIntent(): PendingIntent =
        PendingIntent.getActivity(
            service,
            REQUEST_OPEN_SCREEN,
            Intent(service, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private companion object {
        const val FOREGROUND_TYPE = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        const val CHANNEL_ID = "calls"
        const val NOTIFICATION_ID = 33
        const val REQUEST_OPEN_SCREEN = 100
        const val ACTION_PREFIX = "io.github.tomiwu.callfilter.CALL_"
    }
}
