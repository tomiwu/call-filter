package io.github.tomiwu.callfilter.app

import android.app.Application
import android.util.Log
import io.github.tomiwu.callfilter.BuildConfig
import io.github.tomiwu.callfilter.app.audio.MicPostAnswerTiming
import io.github.tomiwu.callfilter.app.audio.SpeakerGreetingPlayer
import io.github.tomiwu.callfilter.app.audio.VoskSpeechToText
import io.github.tomiwu.callfilter.app.telegram.TelegramBotNotifier
import io.github.tomiwu.callfilter.core.ContactsPort
import io.github.tomiwu.callfilter.core.EmptyContactsPort
import io.github.tomiwu.callfilter.core.GreetingPlayerPort
import io.github.tomiwu.callfilter.core.RemoteSpeechPattern
import io.github.tomiwu.callfilter.core.SpeechToTextPort
import io.github.tomiwu.callfilter.core.TelegramNotifierPort
import io.github.tomiwu.callfilter.core.telegramConfig

/**
 * Edge: the one last-resort guard of the app.
 * It writes one log line with the exception class only. The message can contain a phone number,
 * so the guard does not log it. Then the default handler stops the process.
 */
class CallFilterApplication : Application() {
    val contactsPort: ContactsPort = EmptyContactsPort()

    fun newGreetingPlayer(): GreetingPlayerPort = SpeakerGreetingPlayer(applicationContext)

    /**
     * The remote speech detector is a conservative placeholder: it never reports an obvious auto-dialer,
     * so no call is dropped as a robocall until a real detector replaces it.
     */
    fun newPostAnswerTiming(): MicPostAnswerTiming =
        MicPostAnswerTiming(applicationContext) { RemoteSpeechPattern.Other }

    fun newSpeechToText(): SpeechToTextPort = VoskSpeechToText(applicationContext)

    /** The token and chat id come from the build config. A build without them returns a config error on send. */
    fun newTelegramNotifier(): TelegramNotifierPort =
        TelegramBotNotifier(telegramConfig(BuildConfig.TELEGRAM_BOT_TOKEN, BuildConfig.TELEGRAM_CHAT_ID))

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
