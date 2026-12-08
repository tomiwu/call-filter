package io.github.tomiwu.callfilter.app.dialer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.telecom.Call
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.app.logWarn
import io.github.tomiwu.callfilter.core.RingDecision
import io.github.tomiwu.callfilter.core.RingOutput
import io.github.tomiwu.callfilter.core.RingerMode
import io.github.tomiwu.callfilter.core.catching
import io.github.tomiwu.callfilter.core.ringOutput

/**
 * Edge: plays the ringtone and the vibration for one incoming call.
 * The service sets `android.telecom.IN_CALL_SERVICE_RINGING`, so Telecom does not ring: this class does.
 * The core decides what rings ([io.github.tomiwu.callfilter.core.ringOutput]). This class only plays it.
 * It follows the system ringer switch. It keeps no call number and logs none.
 */
@Suppress("DEPRECATION")
class IncomingRinger(
    private val context: Context,
) {
    private var ringingCall: Call? = null
    private var ringtone: Ringtone? = null

    private fun ringerMode(): RingerMode =
        when (context.getSystemService(AudioManager::class.java).ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> RingerMode.Silent
            AudioManager.RINGER_MODE_VIBRATE -> RingerMode.Vibrate
            else -> RingerMode.Normal
        }

    /** Rings for [call] as [decision] and the ringer switch say. A silent decision plays nothing. */
    fun ring(
        call: Call,
        decision: RingDecision,
    ) {
        logStep("ring", "decision ${decision.name}")
        start(call, ringOutput(decision, ringerMode()))
    }

    /** Starts [output] for [call]. It does nothing when the call has left the ringing state in the meantime. */
    @Synchronized
    private fun start(
        call: Call,
        output: RingOutput,
    ) {
        if (call.state == Call.STATE_RINGING && (output.sound || output.vibration)) {
            stopNow()
            ringingCall = call
            catching("ringer start") {
                if (output.sound) playRingtone()
                if (output.vibration) vibrate()
            }.onLeft { logWarn("ringer", "start failed") }
            logStep("ringer", "started sound=${output.sound} vibration=${output.vibration}")
        }
    }

    /** Stops the ringer when it rings for [call]. */
    @Synchronized
    fun stop(call: Call) {
        if (ringingCall === call) {
            stopNow()
            logStep("ringer", "stopped")
        }
    }

    /** Stops the ringer for any call. */
    @Synchronized
    fun stopAll() {
        stopNow()
    }

    private fun stopNow() {
        ringingCall = null
        ringtone?.stop()
        ringtone = null
        context.getSystemService(Vibrator::class.java)?.cancel()
    }

    private fun playRingtone() {
        RingtoneManager
            .getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE)
            ?.let { uri -> RingtoneManager.getRingtone(context, uri) }
            ?.also { tone ->
                tone.audioAttributes = RING_ATTRIBUTES
                tone.isLooping = true
                tone.play()
                ringtone = tone
            }
    }

    private fun vibrate() {
        context
            .getSystemService(Vibrator::class.java)
            ?.takeIf { vibrator -> vibrator.hasVibrator() }
            ?.vibrate(VibrationEffect.createWaveform(VIBRATION_PATTERN_MS, REPEAT_FROM_START), RING_ATTRIBUTES)
    }

    private companion object {
        const val REPEAT_FROM_START = 0
        val VIBRATION_PATTERN_MS = longArrayOf(0L, 800L, 1_200L)
        val RING_ATTRIBUTES: AudioAttributes =
            AudioAttributes
                .Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
    }
}
