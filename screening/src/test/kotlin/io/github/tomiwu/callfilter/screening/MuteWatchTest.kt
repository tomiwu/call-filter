package io.github.tomiwu.callfilter.screening

import arrow.core.None
import io.github.tomiwu.callfilter.app.audio.PumpWindow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicBoolean

class MuteWatchTest {
    private val silent = PumpWindow().add(ShortArray(4), 4).add(ShortArray(4), 4)
    private val heard = silent.add(shortArrayOf(5, -9), 2)

    @Test
    fun `only zero reads after the mute give a warning with numbers only`() {
        val warning = captureSilentAfterMute(silent, uplinkMuted = true).getOrNull().orEmpty()

        assertTrue(warning.startsWith("capture silent after mute"))
        assertTrue(warning.contains("reads=2 zeroReads=2"))
    }

    @Test
    fun `zero reads before the mute give no warning`() {
        assertEquals(None, captureSilentAfterMute(silent, uplinkMuted = false))
    }

    @Test
    fun `a window with real audio after the mute gives no warning`() {
        assertEquals(None, captureSilentAfterMute(heard, uplinkMuted = true))
    }

    @Test
    fun `an empty window gives no warning`() {
        assertEquals(None, captureSilentAfterMute(PumpWindow(), uplinkMuted = true))
    }

    @Test
    fun `the watch remembers the mute and passes it on`() {
        val muted = AtomicBoolean(false)
        val inner = FakeControl()
        val control = MuteWatchingControl(inner, muted)

        control.releaseToOwner()
        assertFalse(muted.get())
        control.muteUplink()

        assertTrue(muted.get())
        assertEquals(1, inner.muteCalls)
        assertEquals(1, inner.releaseCalls)
    }

    @Test
    fun `a release to the owner clears the mute memory`() {
        val muted = AtomicBoolean(false)
        val control = MuteWatchingControl(FakeControl(), muted)

        control.muteUplink()
        control.releaseToOwner()

        assertFalse(muted.get())
    }

    @Test
    fun `a hand over to the owner clears the mute memory`() {
        val muted = AtomicBoolean(false)
        val control = MuteWatchingControl(FakeControl(), muted)

        control.muteUplink()
        control.handOverToOwner()

        assertFalse(muted.get())
    }

    @Test
    fun `the live uplink of the ask clip clears the mute memory and the next mute sets it again`() {
        val muted = AtomicBoolean(false)
        val inner = FakeControl()
        val control = MuteWatchingControl(inner, muted)

        control.muteUplink()
        control.unmuteUplink()
        assertFalse(muted.get())
        control.muteUplink()

        assertTrue(muted.get())
        assertEquals(1, inner.unmuteCalls)
    }
}
