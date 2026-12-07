package io.github.tomiwu.callfilter.app.dialer

import android.telecom.Call
import android.telecom.InCallService
import android.util.Log
import io.github.tomiwu.callfilter.app.CallFilterApplication
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.CallPolicyState
import io.github.tomiwu.callfilter.core.DEFAULT_REQUIRED_SILENCE_MS
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.incomingCallStart

class CallFilterInCallService : InCallService() {
    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        val app = application as CallFilterApplication
        dialHandleToPhoneNumber(call.details?.handle?.schemeSpecificPart).fold(
            { logInvalidHandle() },
            { number -> startIncomingCall(number, app, call) },
        )
    }

    private companion object {
        const val TAG = "CallFilterInCall"

        fun logInvalidHandle() {
            Log.w(TAG, "Incoming call ignored: invalid dial handle")
        }

        fun startIncomingCall(
            number: PhoneNumber,
            app: CallFilterApplication,
            call: Call,
        ) {
            incomingCallStart(
                number,
                app.contactsPort,
                DEFAULT_REQUIRED_SILENCE_MS,
                TelecomCallControl(call),
            ).fold(
                { error -> logPolicyRejected(error) },
                { state -> logPolicyStarted(state) },
            )
        }

        fun logPolicyRejected(error: CallFilterError) {
            Log.w(TAG, "Incoming call policy rejected: ${error.javaClass.simpleName}")
        }

        fun logPolicyStarted(state: CallPolicyState) {
            Log.i(TAG, "Incoming call policy started: ${state.javaClass.simpleName}")
        }
    }
}
