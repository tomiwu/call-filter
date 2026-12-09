package io.github.tomiwu.callfilter.screening

import android.content.pm.PackageManager
import android.view.View
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class MemoryFlag(
    var value: Boolean = false,
) : SetupFlag {
    override fun isSet(): Boolean = value

    override fun set() {
        value = true
    }
}

class SetupScreenTest {
    @Test
    fun `a done step shows the done text and no button`() {
        assertEquals(StepView(1, false), stepView(done = true, doneRes = 1, openRes = 2))
    }

    @Test
    fun `an open step shows the open text and the button`() {
        assertEquals(StepView(2, true), stepView(done = false, doneRes = 1, openRes = 2))
    }

    @Test
    fun `the button is visible or gone`() {
        assertEquals(View.VISIBLE, visibilityOf(true))
        assertEquals(View.GONE, visibilityOf(false))
    }

    @Test
    fun `a check result is granted only for PERMISSION_GRANTED`() {
        assertTrue(isGranted(PackageManager.PERMISSION_GRANTED))
        assertFalse(isGranted(PackageManager.PERMISSION_DENIED))
    }

    @Test
    fun `permissions are granted only when every name is granted`() {
        assertTrue(allGranted(listOf("a", "b")) { true })
        assertFalse(allGranted(listOf("a", "b")) { name -> name == "a" })
        assertTrue(allGranted(emptyList()) { false })
    }

    @Test
    fun `the action runs once when the app is ready`() {
        val flag = MemoryFlag()
        var runs = 0

        runOnceWhen(true, flag) { runs++ }
        runOnceWhen(true, flag) { runs++ }

        assertEquals(1, runs)
        assertTrue(flag.value)
    }

    @Test
    fun `the action waits while the app is not ready and keeps the flag free`() {
        val flag = MemoryFlag()
        var runs = 0

        runOnceWhen(false, flag) { runs++ }

        assertEquals(0, runs)
        assertFalse(flag.value)
    }
}
