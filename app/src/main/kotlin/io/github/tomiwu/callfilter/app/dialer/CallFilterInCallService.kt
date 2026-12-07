package io.github.tomiwu.callfilter.app.dialer

import android.telecom.Call
import android.telecom.InCallService
import android.util.Log
import arrow.core.Either
import arrow.core.flatMap
import io.github.tomiwu.callfilter.app.CallFilterApplication
import io.github.tomiwu.callfilter.core.CallDecision
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.DEFAULT_REQUIRED_SILENCE_MS
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.ScreeningPorts
import io.github.tomiwu.callfilter.core.catching
import io.github.tomiwu.callfilter.core.screenIncomingCall
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Edge: wires an incoming call to the screening flow.
 * The flow blocks on the microphone and the speaker, so it runs on one background thread.
 * Logs hold class names only: never a number, a transcript, or a token.
 */
class CallFilterInCallService : InCallService() {
    private val screeningThread: ExecutorService = Executors.newSingleThreadExecutor()

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        if (call.details?.callDirection == Call.Details.DIRECTION_INCOMING) {
            startScreening(call)
        }
    }

    private fun startScreening(call: Call) {
        when (val parsed = dialHandleToPhoneNumber(call.details?.handle?.schemeSpecificPart)) {
            is Either.Left -> Log.w(TAG, "Incoming call ignored: invalid dial handle")
            is Either.Right -> screeningThread.execute { screen(parsed.value, call) }
        }
    }

    override fun onDestroy() {
        screeningThread.shutdown()
        super.onDestroy()
    }

    private fun screen(
        number: PhoneNumber,
        call: Call,
    ) {
        val app = application as CallFilterApplication
        app.newPostAnswerTiming().use { timing ->
            val result =
                catching("call screening") {
                    screenIncomingCall(
                        number,
                        app.contactsPort,
                        DEFAULT_REQUIRED_SILENCE_MS,
                        ScreeningPorts(
                            TelecomCallControl(call),
                            timing,
                            app.newGreetingPlayer(),
                            app.newSpeechToText(),
                            app.newTelegramNotifier(),
                        ),
                    )
                }
            logResult(result.flatMap { inner -> inner })
        }
    }

    private fun logResult(result: Either<CallFilterError, CallDecision>) {
        when (result) {
            is Either.Left -> Log.w(TAG, "Call screening stopped: ${result.value.javaClass.simpleName}")
            is Either.Right -> Log.i(TAG, "Call screening finished: ${result.value.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "CallFilterInCall"
    }
}
