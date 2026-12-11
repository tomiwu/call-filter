// SPDX-License-Identifier: GPL-3.0-only
package org.fossify.phone

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Guard for issue #106: an upstream sync (issue #51) must not bring the Commons "fake version" check back.
 */
class NoFakeVersionCallTest {
    private val sources = File("src/main").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    private fun text(name: String) = sources.first { it.name == name }.readText()

    // AppThemeSurface and AppTheme run FakeVersionCheck inside, so a Compose screen would bring it back.
    private val forbidden = Regex(
        """\b(FakeVersionCheck|fakeVersionCheck|showModdedAppWarning|checkAppSideloading|showSideloadingDialog|AppThemeSurface)\b|\bAppTheme\s*\{"""
    )

    @Test
    fun `no source file calls a Commons fake version or sideloading check`() {
        assertTrue(sources.size > 10, "Run from the phone/ directory: ${File(".").absolutePath}")
        val hits = sources.flatMap { file ->
            file.readLines().withIndex().filter { forbidden.containsMatchIn(it.value) }.map { "${file.path}:${it.index + 1}" }
        }
        assertEquals(emptyList<String>(), hits)
    }

    @Test
    fun `SimpleActivity keeps the package mask for the Commons check`() {
        assertTrue("ModdedAppGuard.packageFor" in text("SimpleActivity.kt"))
    }

    @Test
    fun `the application caps the run count and the sideloading status`() {
        assertTrue("silenceCommonsAppChecks()" in text("CallFilterApplication.kt"))
        assertTrue("SIDELOADING_FALSE" in text("ModdedAppGuard.kt"))
    }
}
