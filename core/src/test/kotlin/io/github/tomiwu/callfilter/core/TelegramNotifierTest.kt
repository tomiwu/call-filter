package io.github.tomiwu.callfilter.core

import arrow.core.left
import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TelegramNotifierTest {
    private val inventedNumber = PhoneNumber("+48111000004")
    private val fakeToken = "123456:FAKE-token-for-tests"
    private val fakeChat = "424242"

    @Test
    fun `pass message names the reason and the invented number`() {
        assertEquals(
            "Call kept (courier): +48111000004",
            passMessageText(inventedNumber, PassReason.Courier),
        )
        assertEquals(
            "Call kept (knows me): +48111000004",
            passMessageText(inventedNumber, PassReason.KnowsMe),
        )
        assertEquals(
            "Call kept (new number): +48111000004",
            passMessageText(inventedNumber, PassReason.NewNumber),
        )
    }

    @Test
    fun `notifyPass sends exactly one message`() {
        val notifier = RecordingTelegramNotifier()
        assertEquals(Unit.right(), notifyPass(inventedNumber, PassReason.Courier, notifier))
        assertEquals(listOf("Call kept (courier): +48111000004"), notifier.sent)
    }

    @Test
    fun `notifyPass returns the send error`() {
        val failure = CallFilterError.TelegramSendFailed("HTTP 500").left()
        val notifier = RecordingTelegramNotifier(failure)
        assertEquals(failure, notifyPass(inventedNumber, PassReason.KnowsMe, notifier))
    }

    @Test
    fun `config accepts a token and a chat id`() {
        val config = telegramConfig(fakeToken, fakeChat)
        assertEquals(TelegramConfig(fakeToken, fakeChat).right(), config)
    }

    @Test
    fun `config rejects a blank token or chat id`() {
        assertEquals(CallFilterError.TelegramNotConfigured("bot token").left(), telegramConfig(" ", fakeChat))
        assertEquals(CallFilterError.TelegramNotConfigured("chat id").left(), telegramConfig(fakeToken, ""))
    }

    @Test
    fun `config text never shows the token`() {
        val text = TelegramConfig(fakeToken, fakeChat).toString()
        assertFalse(text.contains(fakeToken))
        assertTrue(text.contains(fakeChat))
    }

    @Test
    fun `send url holds the token and the sendMessage method`() {
        assertEquals(
            "https://api.telegram.org/bot$fakeToken/sendMessage",
            telegramSendMessageUrl(TelegramConfig(fakeToken, fakeChat)),
        )
    }

    @Test
    fun `http status 200 is success and other statuses are errors`() {
        assertEquals(Unit.right(), telegramHttpResult(200))
        assertEquals(CallFilterError.TelegramSendFailed("HTTP 401").left(), telegramHttpResult(401))
    }

    @Test
    fun `catchingTelegramSend keeps the value`() {
        assertEquals(5.right(), catchingTelegramSend { 5 })
    }

    @Test
    fun `catchingTelegramSend reports only the exception class`() {
        val secretMessage = "https://api.telegram.org/bot$fakeToken/sendMessage"
        val result = catchingTelegramSend { error(secretMessage) }
        assertEquals(CallFilterError.TelegramSendFailed("IllegalStateException").left(), result)
        assertFalse(
            result
                .leftOrNull()
                ?.message
                .orEmpty()
                .contains(fakeToken),
        )
    }

    @Test
    fun `stored settings win over blank build values`() {
        assertEquals(
            TelegramConfig(fakeToken, fakeChat).right(),
            resolvedTelegramConfig(fakeToken, fakeChat, "", ""),
        )
    }

    @Test
    fun `blank stored settings fall back to the build values`() {
        assertEquals(
            TelegramConfig(fakeToken, fakeChat).right(),
            resolvedTelegramConfig(" ", "", fakeToken, fakeChat),
        )
    }

    @Test
    fun `blank stored and build values stay unconfigured`() {
        assertEquals(
            CallFilterError.TelegramNotConfigured("bot token").left(),
            resolvedTelegramConfig("", "", "", fakeChat),
        )
    }
}

class TelegramNotifierSelectionTest {
    @Test
    fun `off setting returns the off notifier and never builds the real one`() {
        val real = RecordingTelegramNotifier()
        val off = RecordingTelegramNotifier()
        var built = false
        val chosen =
            selectTelegramNotifier(enabled = false, off = off) {
                built = true
                real
            }
        assertEquals(Unit.right(), chosen.send("text"))
        assertFalse(built)
        assertEquals(listOf("text"), off.sent)
        assertEquals(emptyList<String>(), real.sent)
    }

    @Test
    fun `on setting returns the real notifier`() {
        val real = RecordingTelegramNotifier()
        val off = RecordingTelegramNotifier()
        val chosen = selectTelegramNotifier(enabled = true, off = off) { real }
        assertEquals(Unit.right(), chosen.send("text"))
        assertEquals(listOf("text"), real.sent)
        assertEquals(emptyList<String>(), off.sent)
    }
}
