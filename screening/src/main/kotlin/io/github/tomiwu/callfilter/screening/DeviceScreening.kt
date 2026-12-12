package io.github.tomiwu.callfilter.screening

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import arrow.core.Either
import arrow.core.getOrElse
import io.github.tomiwu.callfilter.app.audio.CancellableGreeting
import io.github.tomiwu.callfilter.app.audio.MicPostAnswerTiming
import io.github.tomiwu.callfilter.app.audio.MicrophoneReady
import io.github.tomiwu.callfilter.app.audio.SharedMicrophone
import io.github.tomiwu.callfilter.app.audio.SpeakerClipPlayer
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
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.CallLogKey
import io.github.tomiwu.callfilter.core.CallerClassifierPort
import io.github.tomiwu.callfilter.core.ClipSlot
import io.github.tomiwu.callfilter.core.ContactsPort
import io.github.tomiwu.callfilter.core.DEFAULT_REQUIRED_SILENCE_MS
import io.github.tomiwu.callfilter.core.ElapsedClockPort
import io.github.tomiwu.callfilter.core.NoteSlots
import io.github.tomiwu.callfilter.core.PassState
import io.github.tomiwu.callfilter.core.PassThroughPort
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.RemoteSpeechPattern
import io.github.tomiwu.callfilter.core.ScreeningPorts
import io.github.tomiwu.callfilter.core.ScreeningResult
import io.github.tomiwu.callfilter.core.TelegramNotifierPort
import io.github.tomiwu.callfilter.core.TimingLogPort
import io.github.tomiwu.callfilter.core.answerDelayMillis
import io.github.tomiwu.callfilter.core.extractBundledSlots
import io.github.tomiwu.callfilter.core.ringTimeMillis
import io.github.tomiwu.callfilter.core.screenIncomingCall
import io.github.tomiwu.callfilter.core.selectTelegramNotifier
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Edge: the device wiring of the engine. It only builds objects: it has no branch of its own. */
internal class DeviceScreeningDeps(
    private val context: Context,
    private val config: ScreeningConfig,
    private val telecom: TelecomActions,
) : ScreeningDeps {
    private val route = RouteTracker()

    override val contacts: ContactsPort by lazy { DeviceContactsPort(context) }

    override val notes: NoteSaver by lazy { ScreeningNoteStore(context) }

    /** The classifier reads its model once for the whole process, at the first call that needs it. */
    private val classifier: CallerClassifierPort by lazy {
        NgramClassifierAdapter.fromAssets(context.assets::open) { text ->
            extractBundledSlots(text).getOrElse { NoteSlots.EMPTY }
        }
    }

    override fun filterEnabled(): Boolean = allOn(config.filterEnabled, ScreeningSettings(context)::filterOn)

    override fun answerDelayMs(): Long = answerDelayMillis(ScreeningSettings(context).answerDelaySeconds())

    override val clock: ElapsedClockPort = ElapsedClockPort { SystemClock.elapsedRealtime() }

    override fun sleep(ms: Long) = Thread.sleep(ms)

    override fun newGreeting(): CancellableGreeting = SpeakerGreetingPlayer(context)

    override fun newSession(greeting: CancellableGreeting): ScreeningSession =
        DeviceScreeningSession(context, config, greeting, classifier).also { warmUpClassifier() }

    /** Reads the model and the slot tables off the call thread, so the first result of a call need not wait. */
    private fun warmUpClassifier() = thread(isDaemon = true) { classifier.classify("") }

    override fun newControl(call: ScreenedCall): ScreenControl =
        TelecomCallControl(
            call,
            telecom,
            route,
            AudioCallVolume(context.getSystemService(AudioManager::class.java)),
            deviceWaiter(),
        )

    private val passExecutor: ExecutorService = Executors.newSingleThreadExecutor(::passThread)
    private val passScheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor(::passThread)

    override fun newPassThrough(
        call: ScreenedCall,
        control: ScreenControl,
        ended: (PassState) -> Unit,
    ): PassThroughRunner =
        PassThroughRunner(
            call,
            PassEffects(
                call,
                control,
                PassClipPlayers(
                    SpeakerClipPlayer(context, ClipSlot.Connecting),
                    SpeakerClipPlayer(context, ClipSlot.CannotTalk),
                ),
                ScheduledRingTimer(passScheduler),
                ringTimeMillis(ScreeningSettings(context).ringTimeSeconds()),
            ),
            passExecutor,
            ended,
        )

    override fun markMissed(key: CallLogKey) {
        thread(isDaemon = true) { MissedMarker(DeviceCallLogUpdates(context), ::sleep).mark(key) }
    }

    override fun noteAudioRoute(route: Int) = this.route.set(route)
}

/** A daemon thread for the pass-through: it must not keep the process alive. */
private fun passThread(task: Runnable): Thread = Thread(task, "call-filter-pass").also { it.isDaemon = true }

/**
 * Edge: one microphone for one call, shared by the silence window and the listener.
 * The remote speech detector is a conservative placeholder: it never reports an obvious auto-dialer,
 * so no call is dropped as a robocall until a real detector replaces it.
 */
internal class DeviceScreeningSession(
    private val context: Context,
    private val config: ScreeningConfig,
    private val greeting: CancellableGreeting,
    private val classifier: CallerClassifierPort,
) : ScreeningSession {
    private val askClip = SpeakerClipPlayer(context, ClipSlot.AskAgain)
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
        passThrough: PassThroughPort,
    ): Either<CallFilterError, ScreeningResult> =
        screenIncomingCall(
            number,
            contacts,
            DEFAULT_REQUIRED_SILENCE_MS,
            ports(MuteWatchingControl(control, uplinkMuted), passThrough),
        )

    private fun ports(
        control: CallControlPort,
        passThrough: PassThroughPort,
    ) = ScreeningPorts(
        control,
        timing,
        greeting,
        MicrophoneReady(context, microphone),
        VoskSpeechToText(context, microphone, debugBuild = config.debugBuild),
        telegramNotifier(),
        ElapsedClockPort { SystemClock.elapsedRealtime() },
        classifier,
        askClip,
        TimingLogPort { line -> logStep("timing", line) },
        passThrough,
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
        askClip.cancel()
        microphone.cancel()
    }

    override fun close() {
        timing.close()
        microphone.close()
    }
}
