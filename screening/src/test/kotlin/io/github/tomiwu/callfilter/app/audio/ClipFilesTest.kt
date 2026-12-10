package io.github.tomiwu.callfilter.app.audio

import arrow.core.Either
import io.github.tomiwu.callfilter.app.FakeContext
import io.github.tomiwu.callfilter.app.settings.ScreeningSettings
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.ClipSlot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.io.InputStream

class ClipFilesTest {
    private val bytes = ByteArray(100) { 1 }

    private class BrokenStream : InputStream() {
        override fun read(): Int = throw IOException("broken")
    }

    @Test
    fun `no clip is stored at first`(
        @TempDir dir: File,
    ) {
        ClipSlot.entries.forEach { assertEquals(false, hasClip(FakeContext(dir = dir), it)) }
    }

    @Test
    fun `each slot has its own private file`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)

        assertEquals(true, replaceClip(context, ClipSlot.Connecting, bytes.inputStream(), 1_000))

        assertEquals(true, hasClip(context, ClipSlot.Connecting))
        assertEquals(false, hasClip(context, ClipSlot.AskAgain))
        assertEquals(false, hasClip(context, ClipSlot.CannotTalk))
        assertEquals(false, hasCustomGreeting(context))
        assertEquals(File(dir, "connecting.wav"), clipFile(context, ClipSlot.Connecting))
        assertEquals(listOf("connecting.wav"), dir.list().orEmpty().toList())
    }

    @Test
    fun `a clip above the limit or an empty clip is refused and the old clip stays`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)
        replaceClip(context, ClipSlot.AskAgain, bytes.inputStream(), 1_000)

        assertEquals(false, replaceClip(context, ClipSlot.AskAgain, ByteArray(2_000).inputStream(), 1_000))
        assertEquals(false, replaceClip(context, ClipSlot.AskAgain, ByteArray(0).inputStream(), 1_000))
        assertEquals(100L, clipFile(context, ClipSlot.AskAgain).length())
        assertEquals(listOf("ask_again.wav"), dir.list().orEmpty().toList())
    }

    @Test
    fun `a clip can be cleared and clearing a missing clip is fine`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)
        replaceClip(context, ClipSlot.CannotTalk, bytes.inputStream(), 1_000)

        assertEquals(true, clearClip(context, ClipSlot.CannotTalk))
        assertEquals(false, hasClip(context, ClipSlot.CannotTalk))
        assertEquals(true, clearClip(context, ClipSlot.CannotTalk))
    }

    @Test
    fun `an imported clip is stored with its name and the greeting name stays free`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)
        val settings = ScreeningSettings(context)

        assertEquals(
            ImportResult.Imported,
            importClip(context, ClipSlot.Connecting, bytes.inputStream(), "one.wav", settings),
        )
        assertEquals("one.wav", settings.clipName(ClipSlot.Connecting))
        assertEquals("", settings.clipName(ClipSlot.AskAgain))
        assertEquals("", settings.greetingName())
    }

    @Test
    fun `a clip above the limit is refused and no name is stored`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)
        val settings = ScreeningSettings(context)
        val big = ByteArray(300_001) { 1 }

        assertEquals(
            ImportResult.Refused,
            importClip(context, ClipSlot.AskAgain, big.inputStream(), "big.wav", settings),
        )
        assertEquals(false, hasClip(context, ClipSlot.AskAgain))
        assertEquals("", settings.clipName(ClipSlot.AskAgain))
    }

    @Test
    fun `a clip that cannot be opened or read gives a failure and keeps the old clip`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)
        val settings = ScreeningSettings(context)
        importClip(context, ClipSlot.CannotTalk, bytes.inputStream(), "old.wav", settings)

        assertEquals(ImportResult.Failed, importClip(context, ClipSlot.CannotTalk, null, "x.wav", settings))
        assertEquals(ImportResult.Failed, importClip(context, ClipSlot.CannotTalk, BrokenStream(), "new.wav", settings))
        assertEquals("old.wav", settings.clipName(ClipSlot.CannotTalk))
        assertEquals(100L, clipFile(context, ClipSlot.CannotTalk).length())
    }

    @Test
    fun `remove deletes the clip file and its name`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)
        val settings = ScreeningSettings(context)
        importClip(context, ClipSlot.Connecting, bytes.inputStream(), "one.wav", settings)

        removeClip(context, ClipSlot.Connecting, settings)

        assertEquals(false, hasClip(context, ClipSlot.Connecting))
        assertEquals("", settings.clipName(ClipSlot.Connecting))
    }

    @Test
    fun `the clip check names the slot when the file is missing`(
        @TempDir dir: File,
    ) {
        val present = File(dir, "present.wav").apply { writeBytes(ByteArray(100)) }

        assertEquals(
            CallFilterError.InvalidGreetingAsset("no ask_again imported"),
            clipFileCheck("ask_again", File(dir, "none.wav")).leftOrNull(),
        )
        assertEquals(true, clipFileCheck("ask_again", present).isRight())
    }

    @Test
    fun `one test player exists for each slot and reads the clip file at play time`(
        @TempDir dir: File,
    ) {
        val players = clipTestPlayers(FakeContext(dir = dir))

        assertEquals(ClipSlot.entries.toSet(), players.keys)
    }

    @Test
    fun `a clip player uses the same playback as the greeting player`(
        @TempDir dir: File,
    ) {
        val context = FakeContext(dir = dir)
        val played = mutableListOf<File>()
        val playback =
            object : Playback {
                override fun play(file: File) {
                    played += file
                }

                override fun await(): Either<CallFilterError, Unit> = Either.Right(Unit)

                override fun cancel() = Unit

                override fun release() = Unit
            }
        replaceClip(context, ClipSlot.Connecting, ByteArray(100).inputStream(), 1_000)
        val player = SpeakerClipPlayer(ClipSlot.Connecting, { clipFile(context, ClipSlot.Connecting) }, { playback })

        assertEquals(true, player.check().isRight())
        assertEquals(true, player.start().isRight())
        assertEquals(true, player.awaitFinished().isRight())
        assertEquals(listOf(File(dir, "connecting.wav")), played)
        assertEquals(true, SpeakerClipPlayer(context, ClipSlot.Connecting).check().isRight())
        assertEquals(true, SpeakerClipPlayer(context, ClipSlot.AskAgain).check().isLeft())
    }
}
