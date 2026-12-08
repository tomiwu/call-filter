package io.github.tomiwu.callfilter.app

import android.app.Activity
import android.content.pm.PackageManager
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import io.github.tomiwu.callfilter.R
import io.github.tomiwu.callfilter.app.audio.hasCustomGreeting
import io.github.tomiwu.callfilter.app.dialer.defaultDialerRoleRequestIntent
import io.github.tomiwu.callfilter.app.dialer.isCallAudioServiceEnabled
import io.github.tomiwu.callfilter.app.dialer.isDefaultDialerRoleHeld
import io.github.tomiwu.callfilter.app.settings.TelegramDeviceSettings
import io.github.tomiwu.callfilter.core.DialerReadiness
import io.github.tomiwu.callfilter.core.dialerReadiness

internal fun Activity.renderCallFilterScreen(requiredPermissions: Array<String>) {
    renderDialerStatus()
    renderPermissions(requiredPermissions)
    renderListening()
    renderGreeting()
    renderTelegram()
    renderModel()
}

private fun Activity.renderDialerStatus() {
    val readiness = dialerReadiness(isDefaultDialerRoleHeld())
    findViewById<TextView>(R.id.dialer_status).setText(
        when (readiness) {
            DialerReadiness.Ready -> R.string.status_ready
            DialerReadiness.NotDefaultDialer -> R.string.status_not_ready
        },
    )
    findViewById<Button>(R.id.request_default_dialer).apply {
        val notReady = readiness is DialerReadiness.NotDefaultDialer
        visibility = if (notReady) View.VISIBLE else View.GONE
        isEnabled = notReady && defaultDialerRoleRequestIntent() != null
    }
}

private fun Activity.renderPermissions(requiredPermissions: Array<String>) {
    val granted = requiredPermissions.all { name -> checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED }
    findViewById<TextView>(R.id.permission_status).setText(
        if (granted) R.string.status_permissions_ok else R.string.status_permissions_missing,
    )
    findViewById<Button>(R.id.request_permissions).visibility = if (granted) View.GONE else View.VISIBLE
}

private fun Activity.renderListening() {
    val on = isCallAudioServiceEnabled()
    findViewById<TextView>(
        R.id.listen_status,
    ).setText(if (on) R.string.status_listen_on else R.string.status_listen_off)
    findViewById<Button>(R.id.open_accessibility).visibility = if (on) View.GONE else View.VISIBLE
}

private fun Activity.renderGreeting() {
    val custom = hasCustomGreeting(this)
    findViewById<TextView>(R.id.greeting_status).setText(
        if (custom) R.string.status_greeting_custom else R.string.status_greeting_missing,
    )
    findViewById<Button>(R.id.clear_greeting).visibility = if (custom) View.VISIBLE else View.GONE
}

private fun Activity.renderTelegram() {
    val settings = TelegramDeviceSettings(this)
    val enabled = settings.enabled()
    findViewById<Switch>(R.id.telegram_enabled).isChecked = enabled
    findViewById<View>(R.id.telegram_fields).visibility = if (enabled) View.VISIBLE else View.GONE
    findViewById<TextView>(R.id.telegram_status).setText(
        if (settings.config().fold({ false }, { true })) {
            R.string.status_telegram_ready
        } else {
            R.string.status_telegram_missing
        },
    )
    val chatField = findViewById<EditText>(R.id.telegram_chat_id)
    if (chatField.text.isEmpty() && settings.hasChatId()) {
        chatField.setText(settings.chatId())
    }
}

private fun Activity.renderModel() {
    findViewById<TextView>(R.id.model_status).setText(
        if (assets.list(VOSK_MODEL_ASSET)?.isNotEmpty() == true) {
            R.string.status_model_present
        } else {
            R.string.status_model_missing
        },
    )
}

internal const val VOSK_MODEL_ASSET = "vosk-model-small-pl-0.22"
