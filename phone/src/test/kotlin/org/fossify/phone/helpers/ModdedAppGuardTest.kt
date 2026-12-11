// SPDX-License-Identifier: GPL-3.0-only
package org.fossify.phone.helpers

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModdedAppGuardTest {
    private val commons = "org.fossify.commons.activities.BaseSimpleActivity"

    @Test
    fun `the Commons check sees a Fossify package name`() {
        assertEquals(ModdedAppGuard.MASKED_PACKAGE, ModdedAppGuard.packageFor(commons))
        assertTrue(ModdedAppGuard.MASKED_PACKAGE.startsWith("org.fossify.", ignoreCase = true))
    }

    @Test
    fun `any other caller gets no mask`() {
        assertNull(ModdedAppGuard.packageFor("androidx.core.app.NavUtils"))
        assertNull(ModdedAppGuard.packageFor(null))
    }

    @Test
    fun `the run count is capped so the Commons conditions are never true`() {
        assertEquals(ModdedAppGuard.SAFE_RUN_COUNT, ModdedAppGuard.safeRunCount(100))
        assertEquals(ModdedAppGuard.SAFE_RUN_COUNT, ModdedAppGuard.safeRunCount(5000))
        assertEquals(0, ModdedAppGuard.safeRunCount(0))
        assertTrue(ModdedAppGuard.SAFE_RUN_COUNT in 1..50)
    }

    @Test
    fun `callerClass reads the frame after the own frame`() {
        val own = StackTraceElement("a.Own", "getPackageName", "Own.kt", 1)
        assertEquals("b.C", ModdedAppGuard.callerClass(arrayOf(own, StackTraceElement("b.C", "m", "C.kt", 2))))
        assertNull(ModdedAppGuard.callerClass(emptyArray()))
        assertEquals(javaClass.name, callerOfThisMethod())
    }
    private fun callerOfThisMethod() = ModdedAppGuard.callerClass(Throwable().stackTrace)
}
