package io.github.tomiwu.callfilter.app.audio

import io.github.tomiwu.callfilter.app.FakeContext
import io.github.tomiwu.callfilter.app.settings.ScreeningSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.io.InputStream

class GreetingImportTest {
    private val bytes = ByteArray(100) { 1 }

    private class BrokenStream : InputStream() {
        override fun read(): Int = throw IOException("broken")
    }

    @Test
    fun `an imported greeting is stored with its name`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)
        val settings = ScreeningSettings(context)

        assertEquals(ImportResult.Imported, importGreeting(context, bytes.inputStream(), "hello.wav", settings))
        assertEquals(true, hasCustomGreeting(context))
        assertEquals("hello.wav", settings.greetingName())
    }

    @Test
    fun `a file above the limit is refused and no name is stored`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)
        val settings = ScreeningSettings(context)
        val big = ByteArray(300_001) { 1 }

        assertEquals(ImportResult.Refused, importGreeting(context, big.inputStream(), "big.wav", settings))
        assertEquals(false, hasCustomGreeting(context))
        assertEquals("", settings.greetingName())
    }

    @Test
    fun `a file that cannot be opened gives a failure`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)

        assertEquals(ImportResult.Failed, importGreeting(context, null, "x.wav", ScreeningSettings(context)))
    }

    @Test
    fun `a read error gives a failure and keeps the old greeting`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)
        val settings = ScreeningSettings(context)
        importGreeting(context, bytes.inputStream(), "old.wav", settings)

        assertEquals(ImportResult.Failed, importGreeting(context, BrokenStream(), "new.wav", settings))
        assertEquals("old.wav", settings.greetingName())
        assertEquals(100L, customGreetingFile(context).length())
    }

    @Test
    fun `remove deletes the file and the name`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)
        val settings = ScreeningSettings(context)
        importGreeting(context, bytes.inputStream(), "hello.wav", settings)

        removeGreeting(context, settings)

        assertEquals(false, hasCustomGreeting(context))
        assertEquals("", settings.greetingName())
    }
}

class ParseMillisTest {
    @Test
    fun `a number text gives its value`() {
        assertEquals(3_250L, parseMillis("3250"))
    }

    @Test
    fun `a missing or bad text gives zero`() {
        assertEquals(0L, parseMillis(null))
        assertEquals(0L, parseMillis("abc"))
    }
}
