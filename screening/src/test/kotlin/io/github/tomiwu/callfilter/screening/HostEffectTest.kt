package io.github.tomiwu.callfilter.screening

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

private class RecordingNotices : CallNotices {
    val steps = mutableListOf<String>()

    override fun showScreening() {
        steps.add("show-screening")
    }

    override fun clearScreening() {
        steps.add("clear-screening")
    }

    override fun showDropped(reason: String) {
        steps.add("show-dropped:$reason")
    }

    override fun openCall() {
        steps.add("open-call")
    }

    override fun showRinging(note: String) {
        steps.add("show-ringing:$note")
    }

    override fun clearRinging() {
        steps.add("clear-ringing")
    }
}

class HostEffectTest {
    private fun stepsOf(
        state: ScreeningState,
        reason: String = "",
    ): List<String> = RecordingNotices().also { applyScreeningState(state, reason, it) }.steps

    @Test
    fun `Screening shows the quiet notice`() {
        assertEquals(listOf("show-screening"), stepsOf(ScreeningState.Screening))
    }

    @Test
    fun `Passed only removes the notice, the call screen waits for the answer of the owner`() {
        assertEquals(listOf("clear-screening"), stepsOf(ScreeningState.Passed, "courier"))
    }

    @Test
    fun `RingingForOwner removes the screening notice and shows the ring with the note`() {
        assertEquals(
            listOf("clear-screening", "show-ringing:Passed · Courier"),
            stepsOf(ScreeningState.RingingForOwner, "Passed · Courier"),
        )
    }

    @Test
    fun `RingEnded stops the ring and nothing else`() {
        assertEquals(listOf("clear-ringing"), stepsOf(ScreeningState.RingEnded))
    }

    @Test
    fun `Answered opens the call screen of the host`() {
        assertEquals(listOf("open-call"), stepsOf(ScreeningState.Answered))
    }

    @Test
    fun `HandedOver removes the notice and opens the call`() {
        assertEquals(listOf("clear-screening", "open-call"), stepsOf(ScreeningState.HandedOver))
    }

    @Test
    fun `Dropped removes the notice and says why with the label`() {
        assertEquals(listOf("clear-screening", "show-dropped:finance"), stepsOf(ScreeningState.Dropped, "finance"))
    }

    @Test
    fun `Ended only removes the notice`() {
        assertEquals(listOf("clear-screening"), stepsOf(ScreeningState.Ended))
    }
}
