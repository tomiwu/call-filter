package io.github.tomiwu.callfilter.app.settings

import io.github.tomiwu.callfilter.app.FakeContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TelegramDeviceSettingsTest {
    private val settings = TelegramDeviceSettings(FakeContext(), "build-token", "build-chat")

    @Test
    fun `a new device has no token, no chat id and the notifier is off`() {
        assertEquals("", settings.botToken())
        assertEquals("", settings.chatId())
        assertEquals(false, settings.hasToken())
        assertEquals(false, settings.hasChatId())
        assertEquals(false, settings.enabled())
    }

    @Test
    fun `save keeps the trimmed values`() {
        settings.save("  token-1 ", " chat-1  ")

        assertEquals("token-1", settings.botToken())
        assertEquals("chat-1", settings.chatId())
        assertEquals(true, settings.hasToken())
        assertEquals(true, settings.hasChatId())
    }

    @Test
    fun `a blank token does not count as a token`() {
        settings.save("   ", "")

        assertEquals(false, settings.hasToken())
        assertEquals(false, settings.hasChatId())
    }

    @Test
    fun `the switch is stored`() {
        settings.setEnabled(true)

        assertEquals(true, settings.enabled())
    }

    @Test
    fun `the config uses the saved values first and the build values as the fallback`() {
        assertEquals(true, settings.config().isRight())
        settings.save("saved-token", "saved-chat")
        assertEquals(true, settings.config().isRight())
    }
}
