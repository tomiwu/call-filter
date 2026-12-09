package io.github.tomiwu.callfilter.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SetupStatusTest {
    private val allGood =
        SetupInputs(
            defaultPhoneApp = true,
            restrictedAppOpAllowed = true,
            accessibilityOn = true,
            microphoneGranted = true,
            sdkInt = 35,
        )

    private fun okOf(
        inputs: SetupInputs,
        kind: StatusKind,
    ): Boolean = statusRows(inputs).first { it.kind == kind }.ok

    @Test
    fun `the block lists the four rows in a fixed order`() {
        assertEquals(
            listOf(
                StatusKind.DefaultPhone,
                StatusKind.RestrictedSettings,
                StatusKind.Accessibility,
                StatusKind.Microphone,
            ),
            statusRows(allGood).map { it.kind },
        )
    }

    @Test
    fun `every row is ok when everything is set`() {
        assertEquals(listOf(true, true, true, true), statusRows(allGood).map { it.ok })
    }

    @Test
    fun `the default phone row follows the role`() {
        assertEquals(false, okOf(allGood.copy(defaultPhoneApp = false), StatusKind.DefaultPhone))
    }

    @Test
    fun `the accessibility row follows the service switch`() {
        assertEquals(false, okOf(allGood.copy(accessibilityOn = false), StatusKind.Accessibility))
    }

    @Test
    fun `the microphone row follows the permission`() {
        assertEquals(false, okOf(allGood.copy(microphoneGranted = false), StatusKind.Microphone))
    }

    @Test
    fun `restricted settings are needed on Android 13 when the app op blocks and the service is off`() {
        val blocked = allGood.copy(restrictedAppOpAllowed = false, accessibilityOn = false)

        assertEquals(false, okOf(blocked, StatusKind.RestrictedSettings))
    }

    @Test
    fun `restricted settings are allowed when the service already runs`() {
        val running = allGood.copy(restrictedAppOpAllowed = false, accessibilityOn = true)

        assertEquals(true, okOf(running, StatusKind.RestrictedSettings))
    }

    @Test
    fun `restricted settings are allowed below Android 13`() {
        val old = allGood.copy(restrictedAppOpAllowed = false, accessibilityOn = false, sdkInt = 32)

        assertEquals(true, okOf(old, StatusKind.RestrictedSettings))
    }
}
