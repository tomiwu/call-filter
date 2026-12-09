package io.github.tomiwu.callfilter.app.audio

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import arrow.core.getOrElse
import io.github.tomiwu.callfilter.app.contacts.firstName
import io.github.tomiwu.callfilter.app.foldNullable
import io.github.tomiwu.callfilter.app.settings.ScreeningSettings
import io.github.tomiwu.callfilter.core.GREETING_ASSET_MAX_BYTES
import io.github.tomiwu.callfilter.core.catching
import java.io.File
import java.io.InputStream

/**
 * Edge: stores the greeting that the owner picked. This is the only audio file that the app writes.
 * A file that is empty or above the size limit is refused, and the old greeting stays.
 * [source] is null when the picker gave a file that cannot be opened.
 */
internal fun importGreeting(
    context: Context,
    source: InputStream?,
    name: String,
    settings: ScreeningSettings,
): ImportResult =
    source.foldNullable({ ImportResult.Failed }) { stream ->
        catching("greeting import") { replaceCustomGreeting(context, stream, GREETING_ASSET_MAX_BYTES) }
            .fold({ ImportResult.Failed }) { stored -> importResult(stored, name, settings) }
    }

private fun importResult(
    stored: Boolean,
    name: String,
    settings: ScreeningSettings,
): ImportResult =
    if (stored) {
        ImportResult.Imported.also { settings.setGreetingName(name) }
    } else {
        ImportResult.Refused
    }

/** Edge: deletes the greeting file and its name. */
internal fun removeGreeting(
    context: Context,
    settings: ScreeningSettings,
): Boolean = clearCustomGreeting(context).also { settings.setGreetingName("") }

/** Edge: imports the file behind a document picker [uri]. Any platform failure gives [ImportResult.Failed]. */
internal fun importPicked(
    context: Context,
    uri: Uri,
): ImportResult =
    catching("greeting picker") {
        importGreeting(
            context,
            context.contentResolver.openInputStream(uri),
            firstName(context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)),
            ScreeningSettings(context),
        )
    }.getOrElse { ImportResult.Failed }

/** The length in milliseconds from the text of the media metadata. Zero when it is missing or not a number. */
internal fun parseMillis(text: String?): Long = text.foldNullable({ 0L }) { value -> value.toLongOrNull() ?: 0L }

/** Edge: the length of the greeting file. Zero when the file cannot be read. */
internal fun greetingDurationMillis(file: File): Long =
    catching("greeting length") {
        MediaMetadataRetriever().use { retriever ->
            retriever.setDataSource(file.absolutePath)
            parseMillis(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION))
        }
    }.getOrElse { 0L }
