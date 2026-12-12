package io.github.tomiwu.callfilter.app.settings

import io.github.tomiwu.callfilter.app.FakeContext
import io.github.tomiwu.callfilter.core.ClipSlot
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

    @Test
    fun `each clip slot keeps its own name and the greeting name is separate`() {
        settings.setClipName(ClipSlot.Connecting, "one.wav")
        settings.setClipName(ClipSlot.CannotTalk, "three.wav")

        assertEquals("one.wav", settings.clipName(ClipSlot.Connecting))
        assertEquals("", settings.clipName(ClipSlot.AskAgain))
        assertEquals("three.wav", settings.clipName(ClipSlot.CannotTalk))
        assertEquals("", settings.greetingName())

        settings.setClipName(ClipSlot.Connecting, "")
        assertEquals("", settings.clipName(ClipSlot.Connecting))
    }

    @Test
    fun `the answer delay is 10 seconds by default`() {
        assertEquals(10, settings.answerDelaySeconds())
    }

    @Test
    fun `the answer delay is kept`() {
        settings.setAnswerDelaySeconds(25)
        assertEquals(25, settings.answerDelaySeconds())

        settings.setAnswerDelaySeconds(0)
        assertEquals(0, settings.answerDelaySeconds())
    }

    @Test
    fun `an answer delay outside 0 to 30 is kept inside the range`() {
        settings.setAnswerDelaySeconds(45)
        assertEquals(30, settings.answerDelaySeconds())

        settings.setAnswerDelaySeconds(-3)
        assertEquals(0, settings.answerDelaySeconds())
    }

    @Test
    fun `the ring time is 20 seconds by default`() {
        assertEquals(20, settings.ringTimeSeconds())
    }

    @Test
    fun `the ring time is kept`() {
        settings.setRingTimeSeconds(33)

        assertEquals(33, settings.ringTimeSeconds())
    }

    @Test
    fun `a ring time outside 10 to 40 is kept inside the range`() {
        settings.setRingTimeSeconds(90)
        assertEquals(40, settings.ringTimeSeconds())

        settings.setRingTimeSeconds(2)
        assertEquals(10, settings.ringTimeSeconds())
    }
}
