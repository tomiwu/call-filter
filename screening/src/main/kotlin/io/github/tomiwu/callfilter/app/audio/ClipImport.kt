package io.github.tomiwu.callfilter.app.audio

import android.content.Context
import android.net.Uri
import io.github.tomiwu.callfilter.app.settings.ScreeningSettings
import io.github.tomiwu.callfilter.core.ClipSlot
import io.github.tomiwu.callfilter.core.GREETING_ASSET_MAX_BYTES
import java.io.InputStream

/** Edge: stores the clip of [slot] with the same checks as the greeting. */
internal fun importClip(
    context: Context,
    slot: ClipSlot,
    source: InputStream?,
    name: String,
    settings: ScreeningSettings,
): ImportResult =
    importAudio(
        source,
        name,
        "${slot.key} import",
        { stream -> replaceClip(context, slot, stream, GREETING_ASSET_MAX_BYTES) },
    ) { stored -> settings.setClipName(slot, stored) }

/** Edge: deletes the clip file of [slot] and its name. */
internal fun removeClip(
    context: Context,
    slot: ClipSlot,
    settings: ScreeningSettings,
): Boolean = clearClip(context, slot).also { settings.setClipName(slot, "") }

/** Edge: imports the file behind a document picker [uri] as the clip of [slot]. */
internal fun importPickedClip(
    context: Context,
    slot: ClipSlot,
    uri: Uri,
): ImportResult =
    importPickedWith(context, uri, "${slot.key} picker") { stream, name ->
        importClip(context, slot, stream, name, ScreeningSettings(context))
    }
