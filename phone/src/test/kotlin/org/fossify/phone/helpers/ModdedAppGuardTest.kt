// SPDX-License-Identifier: GPL-3.0-only
package org.fossify.phone.helpers

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModdedAppGuardTest {
    private fun trace(callerClass: String?) = listOfNotNull(
        StackTraceElement("a.Own", "getPackageName", "Own.kt", 1),
        callerClass?.let { StackTraceElement(it, "onCreate", "C.kt", 2) },
    ).toTypedArray()

    @Test
    fun `the Commons check sees a Fossify package name`() {
        assertEquals(ModdedAppGuard.MASKED_PACKAGE, ModdedAppGuard.packageFor(trace("org.fossify.commons.activities.BaseSimpleActivity")))
        assertTrue(ModdedAppGuard.MASKED_PACKAGE.startsWith("org.fossify.", ignoreCase = true))
    }

    @Test
    fun `any other caller gets no mask`() {
        assertNull(ModdedAppGuard.packageFor(trace("androidx.core.app.NavUtils")))
        assertNull(ModdedAppGuard.packageFor(trace(null)))
        assertNull(ModdedAppGuard.packageFor(emptyArray()))
    }

    @Test
    fun `the run count is capped so the Commons conditions are never true`() {
        assertEquals(ModdedAppGuard.SAFE_RUN_COUNT, ModdedAppGuard.safeRunCount(100))
        assertEquals(ModdedAppGuard.SAFE_RUN_COUNT, ModdedAppGuard.safeRunCount(5000))
        assertEquals(0, ModdedAppGuard.safeRunCount(0))
        assertTrue(ModdedAppGuard.SAFE_RUN_COUNT in 1..50)
    }
}
