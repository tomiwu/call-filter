package io.github.tomiwu.callfilter.screening

import android.app.Activity
import android.view.View
import android.widget.TextView
import android.widget.Toast
import io.github.tomiwu.callfilter.app.audio.clipFile
import io.github.tomiwu.callfilter.app.audio.clipTestPlayers
import io.github.tomiwu.callfilter.app.audio.greetingDurationMillis
import io.github.tomiwu.callfilter.app.audio.hasClip
import io.github.tomiwu.callfilter.app.audio.removeClip
import io.github.tomiwu.callfilter.app.settings.ScreeningSettings
import io.github.tomiwu.callfilter.core.ClipSlot
import io.github.tomiwu.callfilter.core.clipSummary

/**
 * Edge: the three clip rows of the settings screen. Each row has a title, a help text, a status and the buttons
 * Import, Play and Remove. The status says what the app does when the clip is missing (the rule is in `:core`).
 * It has no branch: the pure helpers in ClipSettingsScreen.kt and `:core` decide.
 */
internal class ClipRows(
    private val activity: Activity,
    private val settings: ScreeningSettings,
) {
    private val players = clipTestPlayers(activity)

    /** Sets the texts and the click actions of one row. [onChanged] runs after a remove. */
    fun wire(
        slot: ClipSlot,
        onChanged: () -> Unit,
    ) {
        val texts = CLIP_TEXTS.getValue(slot)
        textOf(slot, R.id.clip_title).setText(texts.titleRes)
        textOf(slot, R.id.clip_help).setText(texts.helpRes)
        view(slot, R.id.clip_import).setOnClickListener {
            activity.startActivityForResult(greetingPickerIntent(), clipRequestCode(slot))
        }
        view(slot, R.id.clip_play).setOnClickListener {
            players.getValue(slot).play().onLeft { toast(R.string.settings_clip_play_failed) }
        }
        view(slot, R.id.clip_remove).setOnClickListener {
            players.getValue(slot).stop()
            removeClip(activity, slot, settings)
            onChanged()
        }
    }

    /** Shows the status of one row: the stored file, or the rule for a missing clip. */
    fun render(slot: ClipSlot) {
        val stored = hasClip(activity, slot)
        textOf(slot, R.id.clip_summary).text =
            greetingRowText(stored, activity.getString(clipMissingRes(slot))) {
                clipSummary(slot, settings.clipName(slot), greetingDurationMillis(clipFile(activity, slot)))
            }
        view(slot, R.id.clip_play).isEnabled = stored
        view(slot, R.id.clip_remove).isEnabled = stored
    }

    fun stopAll() = eachClip { slot -> players.getValue(slot).stop() }

    private fun view(
        slot: ClipSlot,
        id: Int,
    ): View = activity.findViewById<View>(CLIP_TEXTS.getValue(slot).rowId).findViewById(id)

    private fun textOf(
        slot: ClipSlot,
        id: Int,
    ): TextView = view(slot, id) as TextView

    private fun toast(resId: Int) = Toast.makeText(activity, resId, Toast.LENGTH_SHORT).show()
}
