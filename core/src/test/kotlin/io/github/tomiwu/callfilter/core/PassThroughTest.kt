package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Some
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private typealias S = PassState
private typealias E = PassEvent
private typealias F = PassEffect

private val CLIPS = PassClips(connecting = true, cannotTalk = true)
private val NO_CLIPS = PassClips(connecting = false, cannotTalk = false)

private data class Row(
    val state: PassState,
    val event: PassEvent,
    val next: PassState,
    val effects: List<PassEffect>,
    val log: String?,
)

private val CANNOT_TALK_AND_HANG_UP = listOf(F.StopRinging, F.UnmuteUplink, F.PlayCannotTalk, F.HangUp)

private val ANSWER = listOf(F.StopRinging, F.UnmuteUplink, F.RouteEarpiece, F.OpenCallScreen)

/** The whole table of the machine: each of the 7 states with each of the 6 events. */
private val TABLE: List<Row> =
    listOf(
        Row(S.Connecting, E.ConnectingDone, S.RingingForUser, listOf(F.MuteUplink, F.StartRinging), "ringing"),
        Row(S.Connecting, E.UserAnswered, S.Connecting, emptyList(), null),
        Row(S.Connecting, E.UserDeclined, S.Connecting, emptyList(), null),
        Row(S.Connecting, E.RingTimeElapsed, S.Connecting, emptyList(), null),
        Row(S.Connecting, E.CallerHungUp, S.CallerLeft, emptyList(), "caller_left"),
        Row(S.Connecting, E.Failed, S.Failed, listOf(F.AbortCall), "failed"),
        Row(S.RingingForUser, E.ConnectingDone, S.RingingForUser, emptyList(), null),
        Row(S.RingingForUser, E.UserAnswered, S.Answered, ANSWER, "answered"),
        Row(S.RingingForUser, E.UserDeclined, S.Declined, CANNOT_TALK_AND_HANG_UP, "declined"),
        Row(S.RingingForUser, E.RingTimeElapsed, S.TimedOut, CANNOT_TALK_AND_HANG_UP, "timeout"),
        Row(S.RingingForUser, E.CallerHungUp, S.CallerLeft, listOf(F.StopRinging), "caller_left"),
        Row(S.RingingForUser, E.Failed, S.Failed, listOf(F.StopRinging, F.AbortCall), "failed"),
    ) +
        listOf(S.Answered, S.Declined, S.TimedOut, S.CallerLeft, S.Failed).flatMap { done ->
            E.entries.map { event -> Row(done, event, done, emptyList(), null) }
        }

class PassThroughTest {
    @Test
    fun `the table has one row for every state and event pair`() {
        assertEquals(S.entries.size * E.entries.size, TABLE.size)
        assertEquals(TABLE.size, TABLE.map { it.state to it.event }.toSet().size)
    }

    @Test
    fun `every state and event pair gives the next state, the effects and the log word`() {
        TABLE.forEach { row ->
            val step = passStep(row.state, row.event, CLIPS)

            assertEquals(row.next, step.state, "next state of ${row.state} on ${row.event}")
            assertEquals(row.effects, step.effects, "effects of ${row.state} on ${row.event}")
            assertEquals(row.log?.let { Some(it) } ?: None, step.log, "log of ${row.state} on ${row.event}")
        }
    }

    @Test
    fun `a missing cannot talk clip hangs up with no message and with no unmute`() {
        val clips = PassClips(connecting = true, cannotTalk = false)

        listOf(E.UserDeclined, E.RingTimeElapsed).forEach { event ->
            assertEquals(listOf(F.StopRinging, F.HangUp), passStep(S.RingingForUser, event, clips).effects)
        }
    }

    @Test
    fun `the clips change only the decline and the timeout`() {
        TABLE
            .filterNot { it.state == S.RingingForUser && it.event in setOf(E.UserDeclined, E.RingTimeElapsed) }
            .forEach { row ->
                assertEquals(passStep(row.state, row.event, CLIPS), passStep(row.state, row.event, NO_CLIPS))
            }
    }

    @Test
    fun `the start plays the connecting clip with the microphone open`() {
        val step = passStart(CLIPS)

        assertEquals(S.Connecting, step.state)
        assertEquals(listOf(F.PlayConnecting), step.effects)
        assertEquals(None, step.log)
    }

    @Test
    fun `a missing connecting clip mutes the caller and rings the owner with no message`() {
        val step = passStart(NO_CLIPS)

        assertEquals(S.RingingForUser, step.state)
        assertEquals(listOf(F.MuteUplink, F.StartRinging), step.effects)
        assertEquals(Some("ringing"), step.log)
    }

    @Test
    fun `an answer never plays a clip and the uplink is open before the route changes`() {
        val effects = passStep(S.RingingForUser, E.UserAnswered, CLIPS).effects

        assertFalse(F.PlayCannotTalk in effects)
        assertTrue(effects.indexOf(F.UnmuteUplink) < effects.indexOf(F.RouteEarpiece))
        assertTrue(effects.indexOf(F.StopRinging) < effects.indexOf(F.UnmuteUplink))
    }

    @Test
    fun `no failure unmutes the uplink and no failure leaves the call up`() {
        listOf(S.Connecting, S.RingingForUser).forEach { state ->
            val effects = passStep(state, E.Failed, CLIPS).effects

            assertFalse(F.UnmuteUplink in effects)
            assertEquals(F.AbortCall, effects.last())
        }
    }

    @Test
    fun `each end state names its outcome for the call list`() {
        assertEquals(Some(CallOutcome.AnsweredByYou), S.Answered.outcome)
        assertEquals(Some(CallOutcome.DeclinedByYou), S.Declined.outcome)
        assertEquals(Some(CallOutcome.NoAnswer), S.TimedOut.outcome)
        assertEquals(Some(CallOutcome.CallerLeft), S.CallerLeft.outcome)
        assertEquals(None, S.Failed.outcome)
        assertEquals(None, S.Connecting.outcome)
        assertEquals(None, S.RingingForUser.outcome)
    }

    @Test
    fun `only the two live states are not finished`() {
        assertEquals(listOf(S.Connecting, S.RingingForUser), S.entries.filterNot { it.finished })
    }

    @Test
    fun `only a caller who left is a missed call`() {
        assertEquals(listOf(S.CallerLeft), S.entries.filter { it.missed })
    }

    @Test
    fun `the ring time keeps to the range of the setting`() {
        assertEquals(10, MIN_RING_TIME_SECONDS)
        assertEquals(40, MAX_RING_TIME_SECONDS)
        assertEquals(20, DEFAULT_RING_TIME_SECONDS)
        assertEquals(10, clampRingTimeSeconds(0))
        assertEquals(10, clampRingTimeSeconds(-5))
        assertEquals(25, clampRingTimeSeconds(25))
        assertEquals(40, clampRingTimeSeconds(90))
    }

    @Test
    fun `the ring time in milliseconds is the clamped seconds`() {
        assertEquals(20_000L, ringTimeMillis(DEFAULT_RING_TIME_SECONDS))
        assertEquals(10_000L, ringTimeMillis(3))
        assertEquals(40_000L, ringTimeMillis(41))
    }

    @Test
    fun `the log words are the words of the issue`() {
        val words = TABLE.mapNotNull { it.log }.toSet()

        assertEquals(setOf("ringing", "answered", "declined", "timeout", "caller_left", "failed"), words)
    }
}

class RingOutputTest {
    @Test
    fun `normal mode gives sound and vibration`() {
        assertEquals(RingOutput(sound = true, vibrate = true), ringOutput(RingerMode.Normal, doNotDisturb = false))
    }

    @Test
    fun `vibrate mode gives vibration only`() {
        assertEquals(RingOutput(sound = false, vibrate = true), ringOutput(RingerMode.Vibrate, doNotDisturb = false))
    }

    @Test
    fun `silent mode gives nothing`() {
        assertEquals(RingOutput(sound = false, vibrate = false), ringOutput(RingerMode.Silent, doNotDisturb = false))
    }

    @Test
    fun `do not disturb gives nothing in every ringer mode`() {
        RingerMode.entries.forEach { mode ->
            assertEquals(RingOutput(sound = false, vibrate = false), ringOutput(mode, doNotDisturb = true))
        }
    }

    @Test
    fun `the full screen hint shows only from Android 14 when the permission is off`() {
        assertTrue(fullScreenHintNeeded(sdkInt = 34, canUseFullScreenIntent = false))
        assertFalse(fullScreenHintNeeded(sdkInt = 34, canUseFullScreenIntent = true))
        assertFalse(fullScreenHintNeeded(sdkInt = 33, canUseFullScreenIntent = false))
    }

    @Test
    fun ` the full screen hint reads the permission only from Android 14 `() {
        assertFalse(fullScreenHint(sdkInt = 34) { true })
        assertTrue(fullScreenHint(sdkInt = 34) { false })
        var asked = false
        assertFalse(
            fullScreenHint(sdkInt = 33) {
                asked = true
                false
            },
        )
        assertFalse(asked)
    }

    @Test
    fun ` a blank ring note shows the fallback text `() {
        assertEquals("Parcel", ringNoteText("Parcel", "Incoming call"))
        assertEquals("Incoming call", ringNoteText(" ", "Incoming call"))
    }
}
