package io.github.tomiwu.callfilter.app

import android.app.Application
import android.util.Log
import io.github.tomiwu.callfilter.app.audio.SpeakerGreetingPlayer
import io.github.tomiwu.callfilter.app.audio.VoskSpeechToText
import io.github.tomiwu.callfilter.core.ContactsPort
import io.github.tomiwu.callfilter.core.EmptyContactsPort
import io.github.tomiwu.callfilter.core.GreetingPlayerPort
import io.github.tomiwu.callfilter.core.SpeechToTextPort

/**
 * Edge: the one last-resort guard of the app.
 * It writes one log line with the exception class only. The message can contain a phone number,
 * so the guard does not log it. Then the default handler stops the process.
 */
class CallFilterApplication : Application() {
    val contactsPort: ContactsPort = EmptyContactsPort()

    fun newGreetingPlayer(): GreetingPlayerPort = SpeakerGreetingPlayer(applicationContext)

    fun newSpeechToText(): SpeechToTextPort = VoskSpeechToText(applicationContext)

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
