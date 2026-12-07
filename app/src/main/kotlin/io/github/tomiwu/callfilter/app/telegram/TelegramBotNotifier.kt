package io.github.tomiwu.callfilter.app.telegram

import arrow.core.Either
import arrow.core.flatMap
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.TelegramConfig
import io.github.tomiwu.callfilter.core.TelegramNotifierPort
import io.github.tomiwu.callfilter.core.catchingTelegramSend
import io.github.tomiwu.callfilter.core.telegramHttpResult
import io.github.tomiwu.callfilter.core.telegramSendMessageUrl
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Edge: sends one text with the Telegram Bot API `sendMessage` method.
 * It blocks on the network, so call it from a worker thread. It never logs the token or the URL.
 * Without a config the send returns the config error and makes no request.
 */
class TelegramBotNotifier(
    private val config: Either<CallFilterError, TelegramConfig>,
) : TelegramNotifierPort {
    override fun send(text: String): Either<CallFilterError, Unit> =
        config.flatMap { settings ->
            catchingTelegramSend { post(settings, text) }.flatMap(::telegramHttpResult)
        }

    private fun post(
        settings: TelegramConfig,
        text: String,
    ): Int =
        URL(telegramSendMessageUrl(settings)).openConnection().let { execute(it as HttpURLConnection, settings, text) }

    private fun execute(
        connection: HttpURLConnection,
        settings: TelegramConfig,
        text: String,
    ): Int =
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            connection.outputStream.use { it.write(formBody(settings, text)) }
            connection.responseCode
        } finally {
            connection.disconnect()
        }

    private fun formBody(
        settings: TelegramConfig,
        text: String,
    ): ByteArray = "chat_id=${encode(settings.chatId)}&text=${encode(text)}".toByteArray(Charsets.UTF_8)

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private companion object {
        const val TIMEOUT_MS = 10_000
    }
}
