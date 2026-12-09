package io.github.tomiwu.callfilter.app.audio

import io.github.tomiwu.callfilter.app.FakeContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class CustomGreetingStoreTest {
    private fun bytes(count: Int) = ByteArray(count) { 1 }

    @Test
    fun `no greeting is stored at first`(
        @TempDir dir: File,
    ) {
        assertEquals(false, hasCustomGreeting(FakeContext(dir = dir)))
    }

    @Test
    fun `an imported greeting replaces the old one and can be cleared`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)

        assertEquals(true, replaceCustomGreeting(context, bytes(100).inputStream(), 1_000))
        assertEquals(true, hasCustomGreeting(context))
        assertEquals(100L, customGreetingFile(context).length())
        assertEquals(true, replaceCustomGreeting(context, bytes(50).inputStream(), 1_000))
        assertEquals(50L, customGreetingFile(context).length())
        assertEquals(true, clearCustomGreeting(context))
        assertEquals(false, hasCustomGreeting(context))
    }

    @Test
    fun `a greeting above the limit is refused and the old one stays`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)
        replaceCustomGreeting(context, bytes(10).inputStream(), 1_000)

        assertEquals(false, replaceCustomGreeting(context, bytes(2_000).inputStream(), 1_000))
        assertEquals(10L, customGreetingFile(context).length())
        assertEquals(listOf(CUSTOM_GREETING_FILE_NAME), dir.list().orEmpty().toList())
    }

    @Test
    fun `an empty greeting is refused`(
        @TempDir dir: File,
    ) {
        assertEquals(false, replaceCustomGreeting(FakeContext(dir = dir), ByteArray(0).inputStream(), 1_000))
        assertEquals(emptyList<String>(), dir.list().orEmpty().toList())
    }

    @Test
    fun `an empty file does not count as a greeting`(
        @TempDir dir: File,
    ) {
        val empty = File(dir, "empty.wav").apply { writeBytes(ByteArray(0)) }

        assertEquals(false, greetingStored(empty))
        assertEquals(true, greetingCleared(empty))
    }

    @Test
    fun `a missing file is already cleared`(
        @TempDir dir: File,
    ) {
        assertEquals(true, greetingCleared(File(dir, "none.wav")))
    }

    @Test
    fun `a failed rename removes the temp file`(
        @TempDir dir: File,
    ) {
        val temp = File(dir, "temp.wav").apply { writeBytes(bytes(5)) }

        assertEquals(false, commitGreeting(temp, File(dir, "missing-dir/target.wav"), 1_000))
        assertEquals(false, temp.exists())
    }
}
