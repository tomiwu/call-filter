// SPDX-License-Identifier: GPL-3.0-only
package org.fossify.phone.extensions

import org.fossify.phone.BuildConfig
import org.fossify.phone.activities.DialerActivity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CallIntentSpecTest {
    @Test
    fun `default dialer call targets the own application ID`() {
        val spec = callIntentSpec("+48123456789", canCall = true, isDefaultDialer = true)
        assertEquals("android.intent.action.CALL", spec.action)
        assertEquals("+48123456789", spec.number)
        assertEquals(CallComponent(BuildConfig.APPLICATION_ID, DialerActivity::class.java.name), spec.component)
        assertTrue(spec.component!!.packageName.startsWith("io.github.tomiwu.callfilter"))
    }

    @Test
    fun `an explicit application ID is used for the component`() {
        val spec = callIntentSpec("1", canCall = true, isDefaultDialer = true, applicationId = "x.y.debug")
        assertEquals("x.y.debug", spec.component!!.packageName)
    }

    @Test
    fun `without call permission the action is DIAL`() {
        assertEquals("android.intent.action.DIAL", callIntentSpec("1", canCall = false, isDefaultDialer = true).action)
    }

    @Test
    fun `when the app is not the default dialer the system picks the component`() {
        assertNull(callIntentSpec("1", canCall = true, isDefaultDialer = false).component)
    }
}
