package io.github.tomiwu.callfilter.screening

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.telecom.Call
import io.github.tomiwu.callfilter.app.foldNullable

/**
 * Edge: the notices of one screened call, in a quiet channel (no sound, no heads-up).
 * "Screening a call" is ongoing and has no buttons. "Dropped a call" names the caller and a category label.
 * The text holds no recognised words (ADR 0003). The number shows only in the notice, never in a log.
 */
internal class DeviceCallNotices(
    private val context: Context,
    private val call: Call,
    private val open: (Call) -> Unit,
) : CallNotices {
    private val manager: NotificationManager = context.getSystemService(NotificationManager::class.java)

    override fun showScreening() = post(SCREENING_TAG, context.getString(R.string.notice_screening), ongoing = true)

    override fun clearScreening() = manager.cancel(SCREENING_TAG, call.hashCode())

    override fun showDropped(reason: String) =
        post(DROPPED_TAG, context.getString(R.string.notice_dropped, callerLabel(), reason), ongoing = false)

    override fun openCall() = open(call)

    private fun callerLabel(): String =
        call.details.foldNullable({ unknownCaller() }) { details ->
            details.handle.foldNullable({ unknownCaller() }) { uri -> uri.schemeSpecificPart }
        }

    private fun unknownCaller(): String = context.getString(R.string.notice_unknown_caller)

    private fun post(
        tag: String,
        text: String,
        ongoing: Boolean,
    ) {
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notice_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        manager.notify(
            tag,
            call.hashCode(),
            Notification
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_action_call)
                .setContentTitle(context.getString(R.string.notice_title))
                .setContentText(text)
                .setCategory(Notification.CATEGORY_STATUS)
                .setOngoing(ongoing)
                .build(),
        )
    }

    private companion object {
        const val CHANNEL_ID = "call_filter_screening"
        const val SCREENING_TAG = "call-filter-screening"
        const val DROPPED_TAG = "call-filter-dropped"
    }
}
