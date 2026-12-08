package io.github.tomiwu.callfilter.app

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import io.github.tomiwu.callfilter.R
import io.github.tomiwu.callfilter.app.audio.clearCustomGreeting
import io.github.tomiwu.callfilter.app.audio.replaceCustomGreeting
import io.github.tomiwu.callfilter.app.dialer.accessibilitySettingsIntent
import io.github.tomiwu.callfilter.app.dialer.defaultDialerRoleRequestIntent
import io.github.tomiwu.callfilter.app.settings.TelegramDeviceSettings
import io.github.tomiwu.callfilter.core.GREETING_ASSET_MAX_BYTES
import io.github.tomiwu.callfilter.core.requiredPermissions

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<Button>(R.id.request_default_dialer).setOnClickListener {
            defaultDialerRoleRequestIntent()?.let { startActivity(it) }
        }
        findViewById<Button>(R.id.request_permissions).setOnClickListener {
            requestPermissions(REQUIRED_PERMISSIONS, REQUEST_PERMISSIONS)
        }
        findViewById<Button>(R.id.open_accessibility).setOnClickListener {
            startActivity(accessibilitySettingsIntent())
        }
        findViewById<Button>(R.id.import_greeting).setOnClickListener { openGreetingPicker() }
        findViewById<Button>(R.id.clear_greeting).setOnClickListener {
            clearCustomGreeting(this)
            renderCallFilterScreen(REQUIRED_PERMISSIONS)
        }
        findViewById<Switch>(R.id.telegram_enabled).setOnCheckedChangeListener { _, checked ->
            TelegramDeviceSettings(this).setEnabled(checked)
            renderCallFilterScreen(REQUIRED_PERMISSIONS)
        }
        findViewById<Button>(R.id.save_telegram).setOnClickListener { saveTelegram() }
        renderCallFilterScreen(REQUIRED_PERMISSIONS)
    }

    override fun onResume() {
        super.onResume()
        renderCallFilterScreen(REQUIRED_PERMISSIONS)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        renderCallFilterScreen(REQUIRED_PERMISSIONS)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_GREETING && resultCode == RESULT_OK) {
            importGreeting(data)
        }
        renderCallFilterScreen(REQUIRED_PERMISSIONS)
    }

    @Suppress("DEPRECATION")
    private fun openGreetingPicker() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("audio/*"),
            REQUEST_GREETING,
        )
    }

    private fun importGreeting(data: Intent?) {
        val imported =
            data?.data?.let { uri ->
                contentResolver.openInputStream(uri)?.let { stream ->
                    replaceCustomGreeting(this, stream, GREETING_ASSET_MAX_BYTES)
                }
            } ?: false
        findViewById<TextView>(R.id.greeting_status).setText(
            if (imported) R.string.status_greeting_custom else R.string.status_greeting_import_failed,
        )
    }

    private fun saveTelegram() {
        val token = findViewById<EditText>(R.id.telegram_token).text.toString()
        val chat = findViewById<EditText>(R.id.telegram_chat_id).text.toString()
        TelegramDeviceSettings(this).save(token, chat)
        findViewById<EditText>(R.id.telegram_token).text.clear()
        renderCallFilterScreen(REQUIRED_PERMISSIONS)
    }

    private companion object {
        const val REQUEST_PERMISSIONS = 1
        const val REQUEST_GREETING = 2
        val REQUIRED_PERMISSIONS: Array<String> = requiredPermissions(Build.VERSION.SDK_INT).toTypedArray()
    }
}
