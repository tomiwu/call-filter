package io.github.tomiwu.callfilter.app.telegram

import arrow.core.Either
import arrow.core.right
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.TelegramNotifierPort

/**
 * Edge: no-op notifier for the default "Telegram off" setting.
 * It makes no network request, reads no token, and logs one line.
 */
class TelegramOffNotifier : TelegramNotifierPort {
    override fun send(text: String): Either<CallFilterError, Unit> = Unit.right().also { logStep("telegram", "off") }
}
