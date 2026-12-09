package io.github.tomiwu.callfilter.app.settings

import android.content.Context
import arrow.core.Either
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.TelegramConfig
import io.github.tomiwu.callfilter.core.resolvedTelegramConfig

/**
 * Edge: stores the bot token and chat id in private app preferences.
 * The build-time token and chat id come from the host app.
 * Backup is off in the manifest. Values are never written to logs by this class.
 */
class TelegramDeviceSettings(
    context: Context,
    private val buildBotToken: String = "",
    private val buildChatId: String = "",
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun botToken(): String = prefs.getString(KEY_TOKEN, "").orEmpty()

    fun chatId(): String = prefs.getString(KEY_CHAT, "").orEmpty()

    /** Off by default. A passed call sends no Telegram request until the owner turns this on. */
    fun enabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun hasToken(): Boolean = botToken().isNotBlank()

    fun hasChatId(): Boolean = chatId().isNotBlank()

    fun save(
        botToken: String,
        chatId: String,
    ) {
        prefs
            .edit()
            .putString(KEY_TOKEN, botToken.trim())
            .putString(KEY_CHAT, chatId.trim())
            .apply()
    }

    fun config(): Either<CallFilterError, TelegramConfig> =
        resolvedTelegramConfig(botToken(), chatId(), buildBotToken, buildChatId)

    private companion object {
        const val PREFS = "telegram"
        const val KEY_TOKEN = "bot_token"
        const val KEY_CHAT = "chat_id"
        const val KEY_ENABLED = "telegram_enabled"
    }
}
