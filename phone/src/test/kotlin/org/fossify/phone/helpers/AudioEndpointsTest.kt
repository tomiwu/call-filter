// SPDX-License-Identifier: GPL-3.0-only
package org.fossify.phone.helpers

import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AudioEndpointsTest {
    private val earpiece = listOf(CallEndpoint.TYPE_SPEAKER, CallEndpoint.TYPE_EARPIECE)

    @Test
    fun `Android 14 uses the endpoint API for the earpiece`() {
        assertTrue(AudioEndpoints.useEndpoint(34, CallAudioState.ROUTE_EARPIECE, earpiece))
        assertTrue(AudioEndpoints.useEndpoint(36, CallAudioState.ROUTE_EARPIECE, earpiece))
    }

    @Test
    fun `Android 13 and older use the old route call`() {
        assertFalse(AudioEndpoints.useEndpoint(33, CallAudioState.ROUTE_EARPIECE, earpiece))
        assertFalse(AudioEndpoints.useEndpoint(29, CallAudioState.ROUTE_EARPIECE, earpiece))
    }

    @Test
    fun `another route or an unknown earpiece endpoint uses the old route call`() {
        assertFalse(AudioEndpoints.useEndpoint(34, CallAudioState.ROUTE_SPEAKER, earpiece))
        assertFalse(AudioEndpoints.useEndpoint(34, CallAudioState.ROUTE_EARPIECE, emptyList()))
    }
}
