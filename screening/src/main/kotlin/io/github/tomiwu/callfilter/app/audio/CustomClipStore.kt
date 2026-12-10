package io.github.tomiwu.callfilter.app.audio

import android.content.Context
import io.github.tomiwu.callfilter.core.ClipSlot
import java.io.File
import java.io.InputStream

/** The app-private copy of the clip of [slot]. The owner imports it in the settings. It never leaves the phone. */
fun clipFile(
    context: Context,
    slot: ClipSlot,
): File = File(context.filesDir, slot.fileName)

fun hasClip(
    context: Context,
    slot: ClipSlot,
): Boolean = greetingStored(clipFile(context, slot))

/**
 * Stores the clip with the same checks as the greeting.
 * A file that is empty or too big is refused, and the old clip stays.
 */
fun replaceClip(
    context: Context,
    slot: ClipSlot,
    source: InputStream,
    maxBytes: Long,
): Boolean =
    writeTempGreeting(File(context.filesDir, "${slot.fileName}.tmp"), source)
        .let { temp -> commitGreeting(temp, clipFile(context, slot), maxBytes) }

fun clearClip(
    context: Context,
    slot: ClipSlot,
): Boolean = greetingCleared(clipFile(context, slot))
