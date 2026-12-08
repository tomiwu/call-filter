package io.github.tomiwu.callfilter.app

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.TextView
import arrow.core.getOrElse
import io.github.tomiwu.callfilter.R
import io.github.tomiwu.callfilter.app.dialer.InCallActions
import io.github.tomiwu.callfilter.app.dialer.InCallAudio
import io.github.tomiwu.callfilter.app.dialer.InCallHub
import io.github.tomiwu.callfilter.core.CallButton
import io.github.tomiwu.callfilter.core.CallPhase
import io.github.tomiwu.callfilter.core.TrackedCall
import io.github.tomiwu.callfilter.core.callTimerText
import io.github.tomiwu.callfilter.core.screenButtons
import io.github.tomiwu.callfilter.core.title

/**
 * Edge: the in-call screen, one activity with two modes.
 * Ringing: caller name or number, Answer, Decline.
 * Ongoing: caller name or number, call timer, Hang up, Mute, Speaker.
 * It reads the registry in [InCallHub] and draws again on each change. It closes when no call is left.
 */
class InCallActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val onHubChange: () -> Unit = { runOnUiThread { render() } }
    private val tick = Runnable { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_in_call)
        BUTTON_IDS.forEach { (button, id) ->
            findViewById<Button>(id).setOnClickListener { InCallActions.press(button) }
        }
    }

    override fun onStart() {
        super.onStart()
        InCallHub.changes.subscribe(onHubChange)
        render()
    }

    override fun onStop() {
        InCallHub.changes.unsubscribe(onHubChange)
        main.removeCallbacks(tick)
        super.onStop()
    }

    private fun render() {
        main.removeCallbacks(tick)
        InCallHub.snapshot().current().fold({ finish() }, { call -> show(call) })
    }

    private fun show(call: TrackedCall) {
        val shown = screenButtons(call.phase)
        BUTTON_IDS.forEach { (button, id) ->
            findViewById<Button>(id).visibility = if (button in shown) View.VISIBLE else View.GONE
        }
        findViewById<TextView>(R.id.call_state).setText(stateLabel(call.phase))
        findViewById<TextView>(R.id.call_title).text =
            call.title().getOrElse { getString(R.string.in_call_unknown_caller) }
        showTimer(call)
        showToggles()
    }

    private fun showTimer(call: TrackedCall) {
        val timer = findViewById<TextView>(R.id.call_timer)
        val ongoing = call.phase == CallPhase.Ongoing
        timer.visibility = if (ongoing) View.VISIBLE else View.GONE
        if (ongoing) {
            timer.text = callTimerText(call.connectedAtMs, System.currentTimeMillis())
            main.postDelayed(tick, TICK_MS)
        }
    }

    private fun showToggles() {
        val audio = InCallAudio.state()
        findViewById<Button>(R.id.mute_button).setText(
            if (audio.muted) R.string.action_mute_on else R.string.action_mute_off,
        )
        findViewById<Button>(R.id.speaker_button).setText(
            if (audio.speaker) R.string.action_speaker_on else R.string.action_speaker_off,
        )
    }

    private companion object {
        const val TICK_MS = 1_000L
        val BUTTON_IDS: List<Pair<CallButton, Int>> =
            listOf(
                CallButton.Answer to R.id.answer_button,
                CallButton.Decline to R.id.decline_button,
                CallButton.HangUp to R.id.hangup_button,
                CallButton.Mute to R.id.mute_button,
                CallButton.Speaker to R.id.speaker_button,
            )
    }
}
