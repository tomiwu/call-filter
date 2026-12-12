package io.github.tomiwu.callfilter.screening

import android.telecom.Call
import android.telecom.CallAudioState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Telecom that grants each route request, except the next [refuse] ones. A grant moves the shared [tracker]. */
private class FakeTelecom(
    private val tracker: RouteTracker,
) : TelecomActions {
    val events = mutableListOf<String>()
    var refuse = 0

    override fun setMuted(muted: Boolean) {
        events.add("muted=$muted")
    }

    override fun setAudioRoute(route: Int) {
        events.add("route=$route")
        if (refuse > 0) refuse-- else tracker.set(route)
    }
}

/** A waiter that checks the condition once and never sleeps. */
private val immediateWaiter = Waiter { _, condition -> condition() }

private class FakeVolume(
    var level: Int = 3,
    private val max: Int = 10,
) : CallVolume {
    override fun current(): Int = level

    override fun max(): Int = max

    override fun set(level: Int) {
        this.level = level
    }

    override fun mode(): Int = 3
}

/** A waiter that answers from a script and never sleeps. */
private class ScriptedWaiter(
    private val answers: MutableList<Boolean>,
) : Waiter {
    val limits = mutableListOf<Long>()
    val conditions = mutableListOf<Boolean>()

    override fun until(
        limitMs: Long,
        condition: () -> Boolean,
    ): Boolean {
        limits.add(limitMs)
        conditions.add(condition())
        return answers.removeFirst()
    }
}

class TelecomCallControlTest {
    private val route = RouteTracker()
    private val telecom = FakeTelecom(route)
    private val volume = FakeVolume()
    private val call = FakeCall(state = Call.STATE_ACTIVE)

    private fun control(vararg answers: Boolean) =
        TelecomCallControl(call, telecom, route, volume, ScriptedWaiter(answers.toMutableList()))

    private fun realControl() = TelecomCallControl(call, telecom, route, volume, immediateWaiter)

    /** A control that did the speaker request, so a release has a route to put back. */
    private fun controlOnSpeaker(before: Int? = null): TelecomCallControl =
        realControl().also { control ->
            before?.let { route.set(it) }
            control.routeToSpeaker()
            control.muteUplink()
            telecom.events.clear()
        }

    @Test
    fun `answer asks Telecom for an audio-only answer`() {
        control().answerAudioOnly()

        assertEquals(1, call.answered)
    }

    @Test
    fun `unmuting the uplink for the ask clip asks Telecom to unmute and keeps the call`() {
        control().unmuteUplink()

        assertEquals(listOf("muted=false"), telecom.events)
        assertEquals(0, call.disconnected)
    }

    @Test
    fun `hang up disconnects the call`() {
        control().hangUp()

        assertEquals(1, call.disconnected)
    }

    @Test
    fun `the call is connected only in the active state`() {
        assertTrue(control().callConnected())

        call.state = Call.STATE_RINGING

        assertFalse(control().callConnected())
    }

    @Test
    fun `the call is live until it disconnects`() {
        assertTrue(control().callLive())

        call.state = Call.STATE_DISCONNECTING

        assertFalse(control().callLive())
    }

    @Test
    fun `speaker route raises the volume and stops at the first confirmed try`() {
        val waiter = ScriptedWaiter(mutableListOf(true, true))
        val control = TelecomCallControl(call, telecom, route, volume, waiter)
        route.set(CallAudioState.ROUTE_SPEAKER)

        control.routeToSpeaker()

        assertEquals(listOf("route=${CallAudioState.ROUTE_SPEAKER}"), telecom.events)
        assertEquals(10, volume.level)
        assertEquals(listOf(true, true), waiter.conditions)
    }

    @Test
    fun `speaker route tries again once when the first try is not confirmed`() {
        control(true, false, false).routeToSpeaker()

        assertEquals(2, telecom.events.size)
    }

    @Test
    fun `abort mutes the microphone and disconnects`() {
        control().abortScreening()

        assertEquals(listOf("muted=true"), telecom.events)
        assertEquals(1, call.disconnected)
    }

    @Test
    fun `hand over puts the route back, unmutes the microphone and keeps the call`() {
        val control = control(true, true, true)
        route.set(CallAudioState.ROUTE_EARPIECE)
        control.routeToSpeaker()
        route.set(CallAudioState.ROUTE_SPEAKER)
        telecom.events.clear()

        control.handOverToOwner()

        assertEquals(listOf("route=${CallAudioState.ROUTE_EARPIECE}", "muted=false"), telecom.events)
        assertEquals(0, call.disconnected)
    }

    @Test
    fun `mute uplink mutes the call and changes nothing else`() {
        control().muteUplink()

        assertEquals(listOf("muted=true"), telecom.events)
        assertEquals(3, volume.level)
        assertEquals(0, call.disconnected)
    }

    @Test
    fun `release to owner restores the route and the volume, then unmutes`() {
        val control = control(true, true, true)
        route.set(CallAudioState.ROUTE_WIRED_HEADSET)
        control.routeToSpeaker()
        route.set(CallAudioState.ROUTE_SPEAKER)
        control.muteUplink()
        telecom.events.clear()

        control.releaseToOwner()

        assertEquals(listOf("route=${CallAudioState.ROUTE_WIRED_HEADSET}", "muted=false"), telecom.events)
        assertEquals(3, volume.level)
        assertEquals(0, call.disconnected)
    }

    @Test
    fun `release to owner uses the earpiece when no route was known before the screening`() {
        val control = control(true, true, true)
        control.routeToSpeaker()
        telecom.events.clear()

        control.releaseToOwner()

        assertEquals(listOf("route=${CallAudioState.ROUTE_EARPIECE}", "muted=false"), telecom.events)
    }

    @Test
    fun `release to owner without a speaker route still unmutes and uses the earpiece`() {
        control(true).releaseToOwner()

        assertEquals(listOf("route=${CallAudioState.ROUTE_EARPIECE}", "muted=false"), telecom.events)
    }

    @Test
    fun `release to owner puts the route back only when the speaker was not the route before`() {
        val control = control(true, true, true)
        route.set(CallAudioState.ROUTE_SPEAKER)
        control.routeToSpeaker()
        telecom.events.clear()

        control.releaseToOwner()

        assertEquals(listOf("route=${CallAudioState.ROUTE_EARPIECE}", "muted=false"), telecom.events)
    }

    @Test
    fun `release to owner restores the call volume of before the screening`() {
        val control = control(true, true, true)
        control.routeToSpeaker()
        assertEquals(10, volume.level)

        control.releaseToOwner()

        assertEquals(3, volume.level)
    }

    @Test
    fun `release to owner unmutes when Telecom confirms the earpiece at the first request`() {
        val control = controlOnSpeaker(CallAudioState.ROUTE_EARPIECE)

        control.releaseToOwner()

        assertEquals(listOf("route=${CallAudioState.ROUTE_EARPIECE}", "muted=false"), telecom.events)
        assertEquals(CallAudioState.ROUTE_EARPIECE, route.current())
    }

    @Test
    fun `release to owner asks for the route again once and unmutes when the retry is confirmed`() {
        val control = controlOnSpeaker(CallAudioState.ROUTE_EARPIECE)
        telecom.refuse = 1

        control.releaseToOwner()

        val earpiece = "route=${CallAudioState.ROUTE_EARPIECE}"
        assertEquals(listOf(earpiece, earpiece, "muted=false"), telecom.events)
        assertEquals(CallAudioState.ROUTE_EARPIECE, route.current())
    }

    @Test
    fun `release to owner keeps the uplink muted when the route stays on the speaker after the retry`() {
        val control = controlOnSpeaker(CallAudioState.ROUTE_EARPIECE)
        telecom.refuse = 2

        control.releaseToOwner()

        val earpiece = "route=${CallAudioState.ROUTE_EARPIECE}"
        assertEquals(listOf(earpiece, earpiece), telecom.events)
        assertEquals(CallAudioState.ROUTE_SPEAKER, route.current())
        assertEquals(0, call.disconnected)
    }

    @Test
    fun `an unconfirmed earpiece request never ends unmuted on the speaker`() {
        (0..3).forEach { refused ->
            val control = controlOnSpeaker(CallAudioState.ROUTE_EARPIECE)
            telecom.refuse = refused

            control.releaseToOwner()

            val unmuted = telecom.events.contains("muted=false")
            assertFalse(unmuted && route.current() == CallAudioState.ROUTE_SPEAKER, "refused=$refused")
            assertEquals(refused < 2, unmuted, "refused=$refused")
            telecom.events.clear()
            route.set(RouteTracker.UNKNOWN)
        }
    }

    @Test
    fun `release to owner restores the call volume also when the release is blocked`() {
        val control = controlOnSpeaker()
        telecom.refuse = 2

        control.releaseToOwner()

        assertEquals(3, volume.level)
    }

    @Test
    fun `a blocked hand over keeps the uplink muted and the call up for the owner`() {
        val control = controlOnSpeaker()
        telecom.refuse = 2

        control.handOverToOwner()

        assertFalse(telecom.events.contains("muted=false"))
        assertTrue(control.handedOver)
        assertEquals(0, call.disconnected)
    }

    @Test
    fun `release to owner unmutes when the route is not the speaker but Telecom never confirmed a route`() {
        val control = control(false, false)

        control.releaseToOwner()

        assertEquals("muted=false", telecom.events.last())
    }

    @Test
    fun `hang up mutes the uplink before it disconnects`() {
        control().hangUp()

        assertEquals(listOf("muted=true"), telecom.events)
        assertEquals(1, call.disconnected)
    }

    @Test
    fun `the control reports a hand over only after one`() {
        val control = control(true)
        assertEquals(false, control.handedOver)

        control.handOverToOwner()

        assertEquals(true, control.handedOver)
    }

    @Test
    fun `restore puts the first volume back once and unmutes`() {
        val control = control(true, true)
        route.set(CallAudioState.ROUTE_SPEAKER)
        control.routeToSpeaker()

        control.restore()
        assertEquals(3, volume.level)
        volume.level = 7
        control.restore()

        assertEquals(7, volume.level)
        assertEquals(listOf("muted=false", "muted=false"), telecom.events.filter { it.startsWith("muted") })
    }

    @Test
    fun `the first volume is saved on the first raise only`() {
        val control = control(true, true, true, true)
        route.set(CallAudioState.ROUTE_SPEAKER)
        control.routeToSpeaker()
        control.routeToSpeaker()

        control.restore()

        assertEquals(3, volume.level)
    }

    @Test
    fun `restore with no raise does not change the volume`() {
        control().restore()

        assertEquals(3, volume.level)
    }

    @Test
    fun `noteRoute only logs`() {
        control().noteRoute("greeting-start")

        assertTrue(telecom.events.isEmpty())
    }

    @Test
    fun `the call state names are short words`() {
        assertEquals("ACTIVE", callStateName(Call.STATE_ACTIVE))
        assertEquals("OTHER(99)", callStateName(99))
    }

    @Test
    fun `the audio route names are short words`() {
        assertEquals("SPEAKER", audioRouteName(CallAudioState.ROUTE_SPEAKER))
        assertEquals("OTHER(0)", audioRouteName(0))
    }

    @Test
    fun `the route tracker starts unknown and keeps the last route`() {
        assertEquals(RouteTracker.UNKNOWN, route.current())

        route.set(CallAudioState.ROUTE_EARPIECE)

        assertEquals(CallAudioState.ROUTE_EARPIECE, route.current())
    }

    @Test
    fun `tryUntil stops at the first success and gives false after the last failure`() {
        var tries = 0

        assertTrue(tryUntil(3) { (++tries) == 2 })
        assertEquals(2, tries)
        tries = 0
        assertFalse(tryUntil(2) { tries++ < 0 })
        assertEquals(2, tries)
        assertFalse(tryUntil(0) { true })
    }

    @Test
    fun `routeToEarpiece asks for the earpiece, puts the call volume back and leaves the mute alone`() {
        val control = controlOnSpeaker(before = CallAudioState.ROUTE_EARPIECE)
        volume.level = 10

        control.routeToEarpiece()

        assertEquals(listOf("route=${CallAudioState.ROUTE_EARPIECE}"), telecom.events)
        assertEquals(CallAudioState.ROUTE_EARPIECE, route.current())
        assertEquals(3, volume.level)
    }

    @Test
    fun `routeToEarpiece asks a second time when the first request is not confirmed`() {
        val control = controlOnSpeaker()
        telecom.refuse = 1

        control.routeToEarpiece()

        assertEquals(List(2) { "route=${CallAudioState.ROUTE_EARPIECE}" }, telecom.events)
        assertEquals(CallAudioState.ROUTE_EARPIECE, route.current())
    }
}
