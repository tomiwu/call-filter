package io.github.tomiwu.callfilter.screening

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.VibrationEffect
import android.os.Vibrator
import arrow.core.None
import arrow.core.Option
import arrow.core.Some
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.RingerMode
import io.github.tomiwu.callfilter.core.ringOutput
import java.util.concurrent.atomic.AtomicReference

/** Edge: the sound and the vibration of the phone. A fake takes its place in a unit test. */
internal interface RingDevice {
    fun ringerMode(): RingerMode

    /** True when Do Not Disturb is on, in any of its filters. */
    fun doNotDisturb(): Boolean

    fun playRingtone()

    fun vibrate()

    fun stop()
}

/**
 * Edge: the ring for the owner of a passed call. The app plays the ringtone and the vibration itself:
 * the call is already active, so Telecom does not ring it. The ringer mode and Do Not Disturb decide
 * what plays ([ringOutput] in `:core`). The caller never hears it: the uplink is muted.
 */
internal class Ringer(
    private val device: RingDevice,
) {
    fun start() {
        ringOutput(device.ringerMode(), device.doNotDisturb()).let { output ->
            if (output.sound) device.playRingtone()
            if (output.vibrate) device.vibrate()
            logStep("ringer", "started sound=${output.sound} vibrate=${output.vibrate}")
        }
    }

    fun stop() {
        device.stop()
        logStep("ringer", "stopped")
    }
}

/** Edge: the one ringer of the process. A new ring stops the old one first. */
internal object ActiveRinger {
    private val current = AtomicReference<Option<Ringer>>(None)

    fun start(ringer: Ringer) {
        stop()
        current.set(Some(ringer))
        ringer.start()
    }

    fun stop() {
        current.getAndSet(None).onSome(Ringer::stop)
    }
}

private val RINGER_MODES: Map<Int, RingerMode> =
    mapOf(
        AudioManager.RINGER_MODE_NORMAL to RingerMode.Normal,
        AudioManager.RINGER_MODE_VIBRATE to RingerMode.Vibrate,
        AudioManager.RINGER_MODE_SILENT to RingerMode.Silent,
    )

/** The filters of Do Not Disturb that block a ring: nothing, priority only, alarms only. */
private val DND_FILTERS: Set<Int> =
    setOf(
        NotificationManager.INTERRUPTION_FILTER_NONE,
        NotificationManager.INTERRUPTION_FILTER_PRIORITY,
        NotificationManager.INTERRUPTION_FILTER_ALARMS,
    )

private const val BUZZ_MS = 800L
private val VIBRATION_PATTERN = longArrayOf(0L, BUZZ_MS, BUZZ_MS)

/** Edge: the system ringtone and the vibrator. It has no branch of its own. */
internal class AndroidRingDevice(
    private val context: Context,
) : RingDevice {
    private val ringtone: Ringtone by lazy {
        RingtoneManager
            .getRingtone(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
            .also { tone ->
                tone.audioAttributes =
                    AudioAttributes
                        .Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                tone.isLooping = true
            }
    }

    override fun ringerMode(): RingerMode =
        RINGER_MODES.getOrDefault(
            context.getSystemService(AudioManager::class.java).ringerMode,
            RingerMode.Normal,
        )

    override fun doNotDisturb(): Boolean =
        context.getSystemService(NotificationManager::class.java).currentInterruptionFilter in DND_FILTERS

    override fun playRingtone() = ringtone.play()

    override fun vibrate() =
        context.getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createWaveform(VIBRATION_PATTERN, 0))

    override fun stop() {
        ringtone.stop()
        context.getSystemService(Vibrator::class.java).cancel()
    }
}
