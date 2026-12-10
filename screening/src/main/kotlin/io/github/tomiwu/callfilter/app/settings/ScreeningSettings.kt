package io.github.tomiwu.callfilter.app.settings

import android.content.Context
import io.github.tomiwu.callfilter.core.DEFAULT_ANSWER_DELAY_SECONDS
import io.github.tomiwu.callfilter.core.clampAnswerDelaySeconds

/**
 * Edge: the settings of the call filter in private app preferences.
 * The Telegram values live in [TelegramDeviceSettings].
 * This class holds the filter switch, the name of the greeting and the ring delay.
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

    /** How long an unknown call rings before the filter answers it: 0 to 30 seconds, 10 by default. */
    fun answerDelaySeconds(): Int =
        clampAnswerDelaySeconds(prefs.getInt(KEY_ANSWER_DELAY_S, DEFAULT_ANSWER_DELAY_SECONDS))

    fun setAnswerDelaySeconds(seconds: Int) {
        prefs.edit().putInt(KEY_ANSWER_DELAY_S, clampAnswerDelaySeconds(seconds)).apply()
    }

    private companion object {
        const val PREFS = "call_filter_settings"
        const val KEY_FILTER_ON = "filter_on"
        const val KEY_GREETING_NAME = "greeting_name"
        const val KEY_ANSWER_DELAY_S = "answer_delay_s"
    }
}
