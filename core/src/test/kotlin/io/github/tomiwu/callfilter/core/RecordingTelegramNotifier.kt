package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.right

/** Fake Telegram notifier for tests and CI. It keeps the sent texts in memory and uses no network. */
class RecordingTelegramNotifier(
    private val result: Either<CallFilterError, Unit> = Unit.right(),
) : TelegramNotifierPort {
    private val sentTexts = mutableListOf<String>()
    val sent: List<String> get() = sentTexts.toList()

    override fun send(text: String): Either<CallFilterError, Unit> {
        sentTexts.add(text)
        return result
    }
}
