package io.github.tomiwu.callfilter.screening

import io.github.tomiwu.callfilter.app.audio.ImportResult
import io.github.tomiwu.callfilter.core.ClipAction
import io.github.tomiwu.callfilter.core.ClipSlot

// Pure helpers of the clip rows of the settings screen.

/** The request codes of the clip pickers: one for each slot, after this base. */
internal const val REQUEST_PICK_CLIP_BASE = 10

internal fun clipRequestCode(slot: ClipSlot): Int = REQUEST_PICK_CLIP_BASE + slot.ordinal

/** The slot of a clip picker request, or null when the request is another one. */
internal fun clipSlotForRequest(requestCode: Int): ClipSlot? =
    ClipSlot.entries.firstOrNull { clipRequestCode(it) == requestCode }

/** Runs [action] for each clip slot. The activity has no loop of its own. */
internal fun eachClip(action: (ClipSlot) -> Unit) = ClipSlot.entries.forEach(action)

/** The result of a clip picker with the slot that asked for it, or null. */
internal fun <T : Any, U : Any> pickedClip(
    requestCode: Int,
    resultCode: Int,
    data: T?,
    uriOf: (T) -> U?,
): Pair<ClipSlot, U>? =
    clipSlotForRequest(requestCode)?.let { slot ->
        pickedFor(clipRequestCode(slot), requestCode, resultCode, data, uriOf)?.let { slot to it }
    }

/** The status text for a clip row with no file: it says what the app does without the clip. */
internal val CLIP_MISSING_TEXTS: Map<ClipAction, Int> =
    mapOf(
        ClipAction.MuteAndRing to R.string.settings_clip_missing_mute_and_ring,
        ClipAction.PassUnclear to R.string.settings_clip_missing_pass_unclear,
        ClipAction.HangUpSilently to R.string.settings_clip_missing_hang_up_silently,
    )

internal fun clipMissingRes(slot: ClipSlot): Int = CLIP_MISSING_TEXTS.getValue(slot.whenMissing)

/** The title, the help text and the row of the settings layout of one clip slot. */
internal class ClipTexts(
    val titleRes: Int,
    val helpRes: Int,
    val rowId: Int,
)

internal val CLIP_TEXTS: Map<ClipSlot, ClipTexts> =
    mapOf(
        ClipSlot.Connecting to
            ClipTexts(
                R.string.settings_clip_connecting_title,
                R.string.settings_clip_connecting_help,
                R.id.settings_clip_connecting,
            ),
        ClipSlot.AskAgain to
            ClipTexts(
                R.string.settings_clip_ask_again_title,
                R.string.settings_clip_ask_again_help,
                R.id.settings_clip_ask_again,
            ),
        ClipSlot.CannotTalk to
            ClipTexts(
                R.string.settings_clip_cannot_talk_title,
                R.string.settings_clip_cannot_talk_help,
                R.id.settings_clip_cannot_talk,
            ),
    )

internal val CLIP_IMPORT_MESSAGES: Map<ImportResult, Int> =
    mapOf(
        ImportResult.Imported to R.string.settings_clip_import_done,
        ImportResult.Refused to R.string.settings_clip_import_refused,
        ImportResult.Failed to R.string.settings_clip_import_failed,
    )
