package io.github.tomiwu.callfilter.screening

import android.app.AppOpsManager
import android.content.Intent
import android.widget.SeekBar
import io.github.tomiwu.callfilter.app.FakeContext
import io.github.tomiwu.callfilter.app.audio.ImportResult
import io.github.tomiwu.callfilter.core.ClipAction
import io.github.tomiwu.callfilter.core.ClipSlot
import io.github.tomiwu.callfilter.core.StatusKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SettingsScreenTest {
    @Test
    fun `every switch must be on`() {
        assertEquals(true, allOn({ true }, { true }))
        assertEquals(false, allOn({ true }, { false }))
        assertEquals(false, allOn({ false }, { true }))
    }

    @Test
    fun `a typed secret replaces the saved one after trim`() {
        assertEquals("new", mergedSecret("  new ", "old"))
    }

    @Test
    fun `an empty field keeps the saved secret`() {
        assertEquals("old", mergedSecret("", "old"))
        assertEquals("old", mergedSecret("   ", "old"))
    }

    @Test
    fun `the app op is allowed only for MODE_ALLOWED`() {
        assertEquals(true, appOpAllowed(AppOpsManager.MODE_ALLOWED))
        assertEquals(false, appOpAllowed(AppOpsManager.MODE_ERRORED))
        assertEquals(false, appOpAllowed(AppOpsManager.MODE_IGNORED))
    }

    @Test
    fun `a saved secret shows as set or not set`() {
        assertEquals(R.string.settings_secret_set, secretStatusRes(true))
        assertEquals(R.string.settings_secret_unset, secretStatusRes(false))
    }

    @Test
    fun `every status row has a text and a button`() {
        assertEquals(StatusKind.entries.toSet(), STATUS_TEXTS.keys)
    }

    @Test
    fun `a row shows the yes text when ok and the no text when not`() {
        val text = StatusText(10, 11, 12) { Intent() }

        assertEquals(11, text.answerRes(true))
        assertEquals(12, text.answerRes(false))
    }

    @Test
    fun `every import result has a message`() {
        assertEquals(ImportResult.entries.toSet(), IMPORT_MESSAGES.keys)
    }

    @Test
    fun `the greeting row shows the summary only when a greeting is stored`() {
        assertEquals("none", greetingRowText(false, "none") { "summary" })
        assertEquals("summary", greetingRowText(true, "none") { "summary" })
    }

    @Test
    fun `a pick gives its result only for the greeting request with an OK result`() {
        val ok = android.app.Activity.RESULT_OK

        assertEquals(4, picked(REQUEST_PICK_GREETING, ok, "four") { it.length })
        assertEquals(null, picked(REQUEST_PICK_GREETING, android.app.Activity.RESULT_CANCELED, "four") { it.length })
        assertEquals(null, picked(REQUEST_PICK_GREETING + 1, ok, "four") { it.length })
        assertEquals(null, picked<String, Int>(REQUEST_PICK_GREETING, ok, null) { it.length })
        assertEquals(null, picked<String, Int>(REQUEST_PICK_GREETING, ok, "four") { _ -> null })
    }

    @Test
    fun `every clip slot has its texts and its row`() {
        assertEquals(ClipSlot.entries.toSet(), CLIP_TEXTS.keys)
        assertEquals(
            ClipSlot.entries.size,
            CLIP_TEXTS.values
                .map { it.rowId }
                .toSet()
                .size,
        )
    }

    @Test
    fun `every missing-clip rule has a status text and a played clip needs none`() {
        assertEquals(ClipSlot.entries.map { it.whenMissing }.toSet(), CLIP_MISSING_TEXTS.keys)
        assertEquals(false, ClipAction.Play in CLIP_MISSING_TEXTS)
        assertEquals(R.string.settings_clip_missing_mute_and_ring, clipMissingRes(ClipSlot.Connecting))
        assertEquals(R.string.settings_clip_missing_pass_unclear, clipMissingRes(ClipSlot.AskAgain))
        assertEquals(R.string.settings_clip_missing_hang_up_silently, clipMissingRes(ClipSlot.CannotTalk))
    }

    @Test
    fun `every import result has a clip message`() {
        assertEquals(ImportResult.entries.toSet(), CLIP_IMPORT_MESSAGES.keys)
    }

    @Test
    fun `each slot has its own picker request code that maps back to the slot`() {
        val codes = ClipSlot.entries.map { clipRequestCode(it) }

        assertEquals(ClipSlot.entries.size, codes.toSet().size)
        assertEquals(false, REQUEST_PICK_GREETING in codes)
        ClipSlot.entries.forEach { assertEquals(it, clipSlotForRequest(clipRequestCode(it))) }
        assertEquals(null, clipSlotForRequest(REQUEST_PICK_GREETING))
    }

    @Test
    fun `eachClip visits every slot once in order`() {
        val seen = mutableListOf<ClipSlot>()

        eachClip { seen += it }

        assertEquals(ClipSlot.entries.toList(), seen)
    }

    @Test
    fun `a clip pick gives the slot and the result only for its own request with an OK result`() {
        val ok = android.app.Activity.RESULT_OK
        val code = clipRequestCode(ClipSlot.AskAgain)

        assertEquals(ClipSlot.AskAgain to 4, pickedClip(code, ok, "four") { it.length })
        assertEquals(null, pickedClip(code, android.app.Activity.RESULT_CANCELED, "four") { it.length })
        assertEquals(null, pickedClip(REQUEST_PICK_GREETING, ok, "four") { it.length })
        assertEquals(null, pickedClip<String, Int>(code, ok, null) { it.length })
        assertEquals(null, pickedClip<String, Int>(code, ok, "four") { _ -> null })
        assertEquals(null, picked(code, ok, "four") { it.length })
    }

    @Test
    fun `the answer delay slider reports each position and nothing else`() {
        val seen = mutableListOf<Int>()
        val listener = AnswerDelayListener { seconds -> seen.add(seconds) }
        val bar = SeekBar(FakeContext())

        listener.onProgressChanged(bar, 7, true)
        listener.onStartTrackingTouch(bar)
        listener.onStopTrackingTouch(bar)
        listener.onProgressChanged(bar, 0, false)

        assertEquals(listOf(7, 0), seen)
    }
}
