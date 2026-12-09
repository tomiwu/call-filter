package io.github.tomiwu.callfilter.app

import android.app.Application
import android.util.Log
import io.github.tomiwu.callfilter.BuildConfig
import io.github.tomiwu.callfilter.app.audio.MicPostAnswerTiming
import io.github.tomiwu.callfilter.app.audio.SharedMicrophone
import io.github.tomiwu.callfilter.app.audio.SpeakerGreetingPlayer
import io.github.tomiwu.callfilter.app.audio.VoskSpeechToText
import io.github.tomiwu.callfilter.app.audio.captureStateText
import io.github.tomiwu.callfilter.app.audio.startedMicrophone
import io.github.tomiwu.callfilter.app.contacts.DeviceContactsPort
import io.github.tomiwu.callfilter.app.settings.TelegramDeviceSettings
import io.github.tomiwu.callfilter.app.telegram.TelegramBotNotifier
import io.github.tomiwu.callfilter.app.telegram.TelegramOffNotifier
import io.github.tomiwu.callfilter.core.ContactsPort
import io.github.tomiwu.callfilter.core.RemoteSpeechPattern
import io.github.tomiwu.callfilter.core.SpeechToTextPort
import io.github.tomiwu.callfilter.core.TelegramNotifierPort
import io.github.tomiwu.callfilter.core.selectTelegramNotifier

/**
 * Edge: the one last-resort guard of the app.
 * It writes one log line with the exception class only. The message can contain a phone number,
 * so the guard does not log it. Then the default handler stops the process.
 */
class CallFilterApplication : Application() {
    val contactsPort: ContactsPort by lazy { DeviceContactsPort(this) }

    fun newGreetingPlayer(): SpeakerGreetingPlayer = SpeakerGreetingPlayer(applicationContext)

    /**
     * The remote speech detector is a conservative placeholder: it never reports an obvious auto-dialer,
     * so no call is dropped as a robocall until a real detector replaces it.
     */
    fun newPostAnswerTiming(microphone: SharedMicrophone): MicPostAnswerTiming =
        MicPostAnswerTiming(applicationContext, microphone) { RemoteSpeechPattern.Other }

    /** One microphone for one call, shared by the silence window and the listener. The call owner closes it. */
    fun newMicrophone(): SharedMicrophone =
        SharedMicrophone(::startedMicrophone) { device, window ->
            logStep("mic-pump", "${window.text()} silenced=${device.silenced()} ${captureStateText(this)}")
        }

    fun newSpeechToText(microphone: SharedMicrophone): SpeechToTextPort =
        VoskSpeechToText(applicationContext, microphone, debugBuild = BuildConfig.DEBUG)

    /**
     * Off by default. Only when the owner turns the setting on, the notifier uses the token and chat id
     * saved on the device. Build values are the fallback.
     */
    fun newTelegramNotifier(): TelegramNotifierPort =
        TelegramDeviceSettings(this, BuildConfig.TELEGRAM_BOT_TOKEN, BuildConfig.TELEGRAM_CHAT_ID).let { settings ->
            selectTelegramNotifier(settings.enabled(), TelegramOffNotifier()) {
                TelegramBotNotifier(settings.config())
            }
        }

    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, cause ->
            Log.e(TAG, "Unexpected failure: ${cause.javaClass.name}")
            previous?.uncaughtException(thread, cause)
        }
    }

    private companion object {
        const val TAG = "CallFilter"
    }
}
