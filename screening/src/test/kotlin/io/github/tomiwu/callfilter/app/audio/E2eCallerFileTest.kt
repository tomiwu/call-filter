package io.github.tomiwu.callfilter.app.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Unit tests run on the debug variant only, so they see the debug test seam. */
class E2eCallerFileTest {
    @Test
    fun `a debug build finds the test file of a part`(
        @TempDir filesDir: File,
    ) {
        File(filesDir, "e2e").mkdirs()
        val file = File(filesDir, "e2e/before.pcm").apply { writeBytes(byteArrayOf(1, 2)) }

        assertEquals(file, e2eCallerFile(filesDir, "before"))
    }

    @Test
    fun `a debug build gives no file when the harness put none`(
        @TempDir filesDir: File,
    ) {
        assertNull(e2eCallerFile(filesDir, "after"))
    }
}
