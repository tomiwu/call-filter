package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right

/**
 * Edge port to send one short Telegram text to the owner. Tests use an in-memory fake.
 * An implementation must never log or return the bot token.
 */
fun interface TelegramNotifierPort {
    fun send(text: String): Either<CallFilterError, Unit>
}

/**
 * Picks the notifier from the device setting. The real notifier is built only when [enabled] is true,
 * so a disabled setting never reads the token. [off] is a no-op notifier.
 */
fun selectTelegramNotifier(
    enabled: Boolean,
    off: TelegramNotifierPort,
    enabledNotifier: () -> TelegramNotifierPort,
): TelegramNotifierPort = if (enabled) enabledNotifier() else off

/** Bot API settings. [toString] hides the token so a log line cannot leak it. */
data class TelegramConfig(
    val botToken: String,
    val chatId: String,
) {
    override fun toString(): String = "TelegramConfig(botToken=<redacted>, chatId=$chatId)"
}

private const val HTTP_OK = 200

/** Builds the config, or reports which setting is missing. Blank values count as missing. */
fun telegramConfig(
    botToken: String,
    chatId: String,
): Either<CallFilterError, TelegramConfig> =
    when {
        botToken.isBlank() -> CallFilterError.TelegramNotConfigured("bot token").left()
        chatId.isBlank() -> CallFilterError.TelegramNotConfigured("chat id").left()
        else -> TelegramConfig(botToken, chatId).right()
    }

/** Prefers values stored on the device. Blank stored values fall back to the build values. */
fun resolvedTelegramConfig(
    storedBotToken: String,
    storedChatId: String,
    buildBotToken: String,
    buildChatId: String,
): Either<CallFilterError, TelegramConfig> =
    telegramConfig(
        storedBotToken.ifBlank { buildBotToken },
        storedChatId.ifBlank { buildChatId },
    )

/** The one short text for a passed call. */
fun passMessageText(
    number: PhoneNumber,
    reason: PassReason,
): String = "Call kept (${reason.label}): ${number.e164}"

/** Sends the pass message. Call this only when the decision is a pass. */
fun notifyPass(
    number: PhoneNumber,
    reason: PassReason,
    notifier: TelegramNotifierPort,
): Either<CallFilterError, Unit> = notifier.send(passMessageText(number, reason))

/** The URL holds the token. Do not log it. */
fun telegramSendMessageUrl(config: TelegramConfig): String =
    "https://api.telegram.org/bot${config.botToken}/sendMessage"

fun telegramHttpResult(status: Int): Either<CallFilterError, Unit> =
    when (status) {
        HTTP_OK -> Unit.right()
        else -> CallFilterError.TelegramSendFailed("HTTP $status").left()
    }

/**
 * Runs [block] and reports an exception as [CallFilterError.TelegramSendFailed].
 * Only the exception class is kept. The exception message can hold the request URL, and the URL holds the token.
 */
fun <A> catchingTelegramSend(block: () -> A): Either<CallFilterError, A> =
    Either.catch(block).mapLeft { cause ->
        CallFilterError.TelegramSendFailed(cause.javaClass.simpleName)
    }
