package io.github.tomiwu.callfilter.app.settings

import android.content.Context

/**
 * Edge: the settings of the call filter in private app preferences.
 * The Telegram values live in [TelegramDeviceSettings].
 * This class holds the filter switch and the name of the greeting.
 */
class ScreeningSettings(
    context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** On by default. When it is off, every call rings as in a plain phone app. */
    fun filterOn(): Boolean = prefs.getBoolean(KEY_FILTER_ON, true)

    fun setFilterOn(on: Boolean) {
        prefs.edit().putBoolean(KEY_FILTER_ON, on).apply()
    }

    /** The file name that the owner picked. Empty when none was stored, for example after a copy with adb. */
    fun greetingName(): String = prefs.getString(KEY_GREETING_NAME, "").orEmpty()

    fun setGreetingName(name: String) {
        prefs.edit().putString(KEY_GREETING_NAME, name).apply()
    }

    private companion object {
        const val PREFS = "call_filter_settings"
        const val KEY_FILTER_ON = "filter_on"
        const val KEY_GREETING_NAME = "greeting_name"
    }
}
