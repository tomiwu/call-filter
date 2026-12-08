package io.github.tomiwu.callfilter.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RequiredPermissionsTest {
    private val base = listOf("android.permission.READ_CONTACTS", "android.permission.RECORD_AUDIO")

    @Test
    fun `below Android 13 the app asks for contacts and microphone only`() {
        assertEquals(base, requiredPermissions(sdkInt = 32))
    }

    @Test
    fun `from Android 13 the app also asks for notifications`() {
        assertEquals(base + "android.permission.POST_NOTIFICATIONS", requiredPermissions(sdkInt = 33))
    }
}
