package io.github.tomiwu.callfilter.app.dialer

import android.telecom.Call
import android.telecom.InCallService
import android.util.Log
import io.github.tomiwu.callfilter.app.CallFilterApplication
import io.github.tomiwu.callfilter.core.DEFAULT_REQUIRED_SILENCE_MS
import io.github.tomiwu.callfilter.core.incomingCallStart

class CallFilterInCallService : InCallService() {
    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        val contacts = (application as CallFilterApplication).contactsPort
        dialHandleToPhoneNumber(call.details?.handle?.schemeSpecificPart).fold(
            { Log.w(TAG, "Incoming call ignored: invalid dial handle") },
            { number ->
                incomingCallStart(number, contacts, DEFAULT_REQUIRED_SILENCE_MS, TelecomCallControl(call)).fold(
                    { Log.w(TAG, "Incoming call policy rejected: ${it.javaClass.simpleName}") },
                    { Log.i(TAG, "Incoming call policy started: ${it.javaClass.simpleName}") },
                )
            },
        )
    }

    private companion object {
        const val TAG = "CallFilterInCall"
    }
}
