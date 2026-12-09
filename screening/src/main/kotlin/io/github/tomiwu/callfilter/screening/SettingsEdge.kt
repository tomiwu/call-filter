package io.github.tomiwu.callfilter.screening

import android.Manifest
import android.app.Activity
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import arrow.core.getOrElse
import io.github.tomiwu.callfilter.app.dialer.isCallAudioServiceEnabled
import io.github.tomiwu.callfilter.app.permissionGranted
import io.github.tomiwu.callfilter.app.settings.TelegramDeviceSettings
import io.github.tomiwu.callfilter.core.SetupInputs
import io.github.tomiwu.callfilter.core.StatusRow
import io.github.tomiwu.callfilter.core.catching

/** Edge: reads the four checks of the status block from the device. */
internal fun setupInputs(context: Context): SetupInputs =
    SetupInputs(
        defaultPhoneApp = dialerRoleHeld(context),
        restrictedAppOpAllowed = restrictedAppOpAllowed(context),
        accessibilityOn = context.isCallAudioServiceEnabled(),
        microphoneGranted = context.permissionGranted(Manifest.permission.RECORD_AUDIO),
        sdkInt = Build.VERSION.SDK_INT,
    )

/**
 * Edge: the system answer for restricted settings. Before Android 13 the operation does not exist:
 * the check fails and the answer is true, as the pure rule in `:core` needs.
 * The one check that works from API 29 is deprecated from API 33, so the warning is off here.
 */
@Suppress("DEPRECATION")
private fun restrictedAppOpAllowed(context: Context): Boolean =
    catching("restricted settings check") {
        appOpAllowed(
            context
                .getSystemService(AppOpsManager::class.java)
                .unsafeCheckOpNoThrow(RESTRICTED_SETTINGS_OP, Process.myUid(), context.packageName),
        )
    }.getOrElse { true }

private const val RESTRICTED_SETTINGS_OP = "android:access_restricted_settings"

internal fun greetingPickerIntent(): Intent =
    Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*")

/** Edge: saves the typed values. An empty field keeps the saved value. The fields are cleared at once. */
internal fun saveTelegram(
    telegram: TelegramDeviceSettings,
    token: EditText,
    chat: EditText,
) {
    telegram.save(
        mergedSecret(token.text.toString(), telegram.botToken()),
        mergedSecret(chat.text.toString(), telegram.chatId()),
    )
    token.text.clear()
    chat.text.clear()
}

/** Edge: shows one row for each status line. Each button opens the system screen for its row. */
internal fun showStatus(
    activity: Activity,
    block: LinearLayout,
    rows: List<StatusRow>,
) {
    block.removeAllViews()
    rows.forEach { row -> block.addView(statusView(activity, block, row)) }
}

private fun statusView(
    activity: Activity,
    parent: LinearLayout,
    row: StatusRow,
): View =
    STATUS_TEXTS.getValue(row.kind).let { texts ->
        activity.layoutInflater.inflate(R.layout.item_screening_status, parent, false).also { view ->
            view.findViewById<TextView>(R.id.status_label).text =
                activity.getString(texts.labelRes, activity.getString(texts.answerRes(row.ok)))
            view.findViewById<View>(R.id.status_button).setOnClickListener {
                activity.startActivity(texts.action(activity))
            }
        }
    }
