// SPDX-License-Identifier: GPL-3.0-only
package org.fossify.phone

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Issue #67: an upstream sync (issue #51) must not undo the note screens. The test reads the sources. */
class NoteScreensTest {
    private fun source(path: String) = File("src/main/$path").readText()

    private val noteRow = source("res/layout/item_recent_call.xml").substringAfter("@+id/item_recents_note\"")
        .substringBefore("/>")
    private val activity = source("kotlin/org/fossify/phone/activities/CallActivity.kt")

    @Test
    fun `the note line of a call list row stays on one line, so the row has two lines`() {
        assertTrue("android:maxLines=\"1\"" in noteRow && "android:ellipsize=\"end\"" in noteRow, noteRow)
    }

    @Test
    fun `the call screen has the note block and its buttons go to the state machine`() {
        assertTrue("@+id/call_note_detail" in source("res/layout/activity_call.xml"))
        assertTrue("ScreeningHost.answerPassed()" in activity && "ScreeningHost.declinePassed()" in activity)
    }

    @Test
    fun `the call list opens the note details`() {
        assertTrue("detailFor(" in source("kotlin/org/fossify/phone/adapters/RecentCallsAdapter.kt"))
    }
}
