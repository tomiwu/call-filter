package io.github.tomiwu.callfilter.screening

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import io.github.tomiwu.callfilter.core.fullScreenHint
import io.github.tomiwu.callfilter.core.ringNoteText

/**
 * Edge: the call notification of a passed call that rings for the owner: category call, the note, a full-screen
 * intent, Answer and Decline. The channel has no sound: the app plays the ringtone itself ([Ringer]).
 * A tap opens the ring screen, or the settings of the full-screen alert when it is off.
 * It has no branch of its own: [pick] and `:core` decide.
 */
internal class RingNotification(
    private val context: Context,
    private val manager: NotificationManager,
    private val callerLabel: String,
) {
    fun show(
        id: Int,
        note: String,
    ) {
        manager.createNotificationChannel(ringChannel())
        manager.notify(RING_TAG, id, build(note, ringHint()))
    }

    fun clear(id: Int) {
        manager.cancel(RING_TAG, id)
        PassRingingActivity.closeAll()
    }

    // fullScreenHint calls this only on Android 14 and later.
    @SuppressLint("NewApi")
    private fun fullScreenAllowed(): Boolean = manager.canUseFullScreenIntent()

    /** True when the full-screen alert is off. Then the notification asks the owner to turn it on. */
    private fun ringHint(): Boolean = fullScreenHint(Build.VERSION.SDK_INT, ::fullScreenAllowed)

    /**
     * The call notification: category call, the note, the full-screen intent, Answer and Decline.
     * The channel has no sound: the app plays the ringtone itself ([Ringer]). A tap opens the ring screen,
     * or the settings of the full-screen alert when it is off.
     */
    private fun build(
        note: String,
        hint: Boolean,
    ): Notification =
        Notification
            .Builder(context, RING_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle(context.getString(R.string.ring_title))
            .setContentText(ringNoteText(note, context.getString(R.string.ring_text)))
            .setSubText(pick(hint, { context.getString(R.string.ring_hint) }, { callerLabel }))
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setContentIntent(pick(hint, { settingsIntent() }, { ringScreen(note) }))
            .setFullScreenIntent(ringScreen(note), true)
            .addAction(ringAction(R.string.ring_decline, ACTION_PASS_DECLINE, DECLINE_CODE))
            .addAction(ringAction(R.string.ring_answer, ACTION_PASS_ANSWER, ANSWER_CODE))
            .build()

    private fun ringChannel(): NotificationChannel =
        NotificationChannel(
            RING_CHANNEL_ID,
            context.getString(R.string.ring_channel),
            NotificationManager.IMPORTANCE_HIGH,
        ).also { channel ->
            channel.setSound(null, null)
            channel.enableVibration(false)
        }

    private fun ringScreen(note: String): PendingIntent =
        PendingIntent.getActivity(
            context,
            SCREEN_CODE,
            Intent(context, PassRingingActivity::class.java).putExtra(PassRingingActivity.EXTRA_NOTE, note),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun settingsIntent(): PendingIntent =
        PendingIntent.getActivity(
            context,
            SETTINGS_CODE,
            Intent(FULL_SCREEN_SETTINGS_ACTION, Uri.parse("package:${context.packageName}")),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun ringAction(
        labelRes: Int,
        action: String,
        code: Int,
    ): Notification.Action =
        Notification.Action
            .Builder(
                Icon.createWithResource(context, android.R.drawable.sym_action_call),
                context.getString(labelRes),
                PendingIntent.getBroadcast(
                    context,
                    code,
                    Intent(context, PassActionReceiver::class.java).setAction(action),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            ).build()

    private companion object {
        const val RING_CHANNEL_ID = "call_filter_ring"
        const val RING_TAG = "call-filter-ring"

        /** The value of `Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT`. Only Android 14 and later need it. */
        const val FULL_SCREEN_SETTINGS_ACTION = "android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT"
        const val SCREEN_CODE = 10
        const val SETTINGS_CODE = 11
        const val DECLINE_CODE = 12
        const val ANSWER_CODE = 13
    }
}

/** Picks one of two values. The lambdas keep the unused one from running. */
internal fun <T> pick(
    condition: Boolean,
    yes: () -> T,
    no: () -> T,
): T = if (condition) yes() else no()
