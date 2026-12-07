package io.github.tomiwu.callfilter.app.dialer

import android.telecom.Call
import android.telecom.InCallService
import android.util.Log
import arrow.core.Either
import io.github.tomiwu.callfilter.app.CallFilterApplication
import io.github.tomiwu.callfilter.core.DEFAULT_REQUIRED_SILENCE_MS
import io.github.tomiwu.callfilter.core.incomingCallStart

class CallFilterInCallService : InCallService() {
    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        val contacts = (application as CallFilterApplication).contactsPort
        when (val parsed = dialHandleToPhoneNumber(call.details?.handle?.schemeSpecificPart)) {
            is Either.Left -> {
                Log.w(TAG, "Incoming call ignored: invalid dial handle")
            }

            is Either.Right -> {
                when (
                    val started =
                        incomingCallStart(
                            parsed.value,
                            contacts,
                            DEFAULT_REQUIRED_SILENCE_MS,
                            TelecomCallControl(call),
                        )
                ) {
                    is Either.Left -> {
                        Log.w(TAG, "Incoming call policy rejected: ${started.value.javaClass.simpleName}")
                    }

                    is Either.Right -> {
                        Log.i(TAG, "Incoming call policy started: ${started.value.javaClass.simpleName}")
                    }
                }
            }
        }
    }

    private companion object {
        const val TAG = "CallFilterInCall"
    }
}
