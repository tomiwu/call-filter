package io.github.tomiwu.callfilter.app.settings

import io.github.tomiwu.callfilter.app.FakeContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ScreeningSettingsTest {
    private val settings = ScreeningSettings(FakeContext())

    @Test
    fun `the filter is on by default`() {
        assertEquals(true, settings.filterOn())
    }

    @Test
    fun `the owner can turn the filter off and on`() {
        settings.setFilterOn(false)
        assertEquals(false, settings.filterOn())

        settings.setFilterOn(true)
        assertEquals(true, settings.filterOn())
    }

    @Test
    fun `no greeting name is stored at first`() {
        assertEquals("", settings.greetingName())
    }

    @Test
    fun `the greeting name is kept and can be cleared`() {
        settings.setGreetingName("hello.wav")
        assertEquals("hello.wav", settings.greetingName())

        settings.setGreetingName("")
        assertEquals("", settings.greetingName())
    }
}
