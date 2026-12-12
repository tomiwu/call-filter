// SPDX-License-Identifier: GPL-3.0-only
package org.fossify.phone.helpers

import android.os.Build
import android.os.OutcomeReceiver
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService
import androidx.annotation.RequiresApi

/** Issue #66: the earpiece route of a passed call. API 34 and later use `requestCallEndpointChange`. */
internal object AudioEndpoints {
    @Volatile var available: List<CallEndpoint> = emptyList()

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun useEndpoint(sdkInt: Int, route: Int, types: List<Int>): Boolean =
        sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            route == CallAudioState.ROUTE_EARPIECE && CallEndpoint.TYPE_EARPIECE in types

    fun route(service: InCallService?, route: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) routeApi34(service, route)
        else service?.setAudioRoute(route)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun routeApi34(service: InCallService?, route: Int) {
        val ear = available.firstOrNull { it.endpointType == CallEndpoint.TYPE_EARPIECE }
        if (ear != null && useEndpoint(Build.VERSION.SDK_INT, route, listOf(ear.endpointType))) {
            service?.requestCallEndpointChange(ear, { it.run() }, Ignore)
        } else service?.setAudioRoute(route)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private object Ignore : OutcomeReceiver<Void, CallEndpointException> {
        override fun onResult(result: Void?) = Unit
        override fun onError(error: CallEndpointException) = Unit
    }
}
