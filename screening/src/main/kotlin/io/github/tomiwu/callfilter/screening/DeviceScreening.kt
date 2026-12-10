package io.github.tomiwu.callfilter.screening

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import arrow.core.Either
import io.github.tomiwu.callfilter.app.audio.CancellableGreeting
import io.github.tomiwu.callfilter.app.audio.MicPostAnswerTiming
import io.github.tomiwu.callfilter.app.audio.MicrophoneReady
import io.github.tomiwu.callfilter.app.audio.SharedMicrophone
import io.github.tomiwu.callfilter.app.audio.SpeakerGreetingPlayer
import io.github.tomiwu.callfilter.app.audio.VoskSpeechToText
import io.github.tomiwu.callfilter.app.audio.captureStateText
import io.github.tomiwu.callfilter.app.audio.startedMicrophone
import io.github.tomiwu.callfilter.app.contacts.DeviceContactsPort
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.app.logWarn
import io.github.tomiwu.callfilter.app.settings.ScreeningSettings
import io.github.tomiwu.callfilter.app.settings.TelegramDeviceSettings
import io.github.tomiwu.callfilter.app.telegram.TelegramBotNotifier
import io.github.tomiwu.callfilter.app.telegram.TelegramOffNotifier
import io.github.tomiwu.callfilter.core.CallControlPort
import io.github.tomiwu.callfilter.core.CallDecision
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.ContactsPort
import io.github.tomiwu.callfilter.core.DEFAULT_REQUIRED_SILENCE_MS
import io.github.tomiwu.callfilter.core.ElapsedClockPort
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.RemoteSpeechPattern
import io.github.tomiwu.callfilter.core.ScreeningPorts
import io.github.tomiwu.callfilter.core.TelegramNotifierPort
import io.github.tomiwu.callfilter.core.answerDelayMillis
import io.github.tomiwu.callfilter.core.screenIncomingCall
import io.github.tomiwu.callfilter.core.selectTelegramNotifier
import java.util.concurrent.atomic.AtomicBoolean

/** Edge: the device wiring of the engine. It only builds objects: it has no branch of its own. */
internal class DeviceScreeningDeps(
    private val context: Context,
    private val config: ScreeningConfig,
    private val telecom: TelecomActions,
) : ScreeningDeps {
    private val route = RouteTracker()

    override val contacts: ContactsPort by lazy { DeviceContactsPort(context) }

    override val notes: NoteSaver by lazy { ScreeningNoteStore(context) }

    override fun filterEnabled(): Boolean = allOn(config.filterEnabled, ScreeningSettings(context)::filterOn)

    override fun answerDelayMs(): Long = answerDelayMillis(ScreeningSettings(context).answerDelaySeconds())

    override val clock: ElapsedClockPort = ElapsedClockPort { SystemClock.elapsedRealtime() }

    override fun sleep(ms: Long) = Thread.sleep(ms)

    override fun newGreeting(): CancellableGreeting = SpeakerGreetingPlayer(context)

    override fun newSession(greeting: CancellableGreeting): ScreeningSession =
        DeviceScreeningSession(context, config, greeting)

    override fun newControl(call: ScreenedCall): ScreenControl =
        TelecomCallControl(
            call,
            telecom,
            route,
            AudioCallVolume(context.getSystemService(AudioManager::class.java)),
            deviceWaiter(),
        )

    override fun noteAudioRoute(route: Int) = this.route.set(route)
}

/**
 * Edge: one microphone for one call, shared by the silence window and the listener.
 * The remote speech detector is a conservative placeholder: it never reports an obvious auto-dialer,
 * so no call is dropped as a robocall until a real detector replaces it.
 */
internal class DeviceScreeningSession(
    private val context: Context,
    private val config: ScreeningConfig,
    private val greeting: CancellableGreeting,
) : ScreeningSession {
    private val uplinkMuted = AtomicBoolean(false)
    private val microphone =
        SharedMicrophone(::startedMicrophone) { device, window ->
            logStep("mic-pump", "${window.text()} silenced=${device.silenced()} ${captureStateText(context)}")
            captureSilentAfterMute(window, uplinkMuted.get()).onSome { warning -> logWarn("mic-pump", warning) }
        }
    private val timing = MicPostAnswerTiming(context, microphone) { RemoteSpeechPattern.Other }

    override fun screen(
        number: PhoneNumber,
        contacts: ContactsPort,
        control: CallControlPort,
    ): Either<CallFilterError, CallDecision> =
        screenIncomingCall(
            number,
            contacts,
            DEFAULT_REQUIRED_SILENCE_MS,
            ports(MuteWatchingControl(control, uplinkMuted)),
        )

    private fun ports(control: CallControlPort) =
        ScreeningPorts(
            control,
            timing,
            greeting,
            MicrophoneReady(context, microphone),
            VoskSpeechToText(context, microphone, debugBuild = config.debugBuild),
            telegramNotifier(),
            ElapsedClockPort { SystemClock.elapsedRealtime() },
        )

    /** Off by default. Only when the owner turns the setting on, the notifier uses the token and chat id. */
    private fun telegramNotifier(): TelegramNotifierPort =
        TelegramDeviceSettings(context, config.telegramBotToken, config.telegramChatId).let { settings ->
            selectTelegramNotifier(settings.enabled(), TelegramOffNotifier()) {
                TelegramBotNotifier(settings.config())
            }
        }

    override fun stopReads() {
        greeting.cancel()
        microphone.cancel()
    }

    override fun close() {
        timing.close()
        microphone.close()
    }
}
