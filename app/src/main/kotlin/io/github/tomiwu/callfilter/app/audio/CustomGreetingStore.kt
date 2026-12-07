package io.github.tomiwu.callfilter.app.audio

import android.content.Context
import java.io.File
import java.io.InputStream

const val CUSTOM_GREETING_FILE_NAME = "greeting.wav"

fun customGreetingFile(context: Context): File = File(context.filesDir, CUSTOM_GREETING_FILE_NAME)

fun hasCustomGreeting(context: Context): Boolean = customGreetingFile(context).let { it.isFile && it.length() > 0L }

fun replaceCustomGreeting(
    context: Context,
    source: InputStream,
    maxBytes: Long,
): Boolean =
    writeTempGreeting(File(context.filesDir, "$CUSTOM_GREETING_FILE_NAME.tmp"), source)
        .let { temp -> commitGreeting(temp, customGreetingFile(context), maxBytes) }

fun clearCustomGreeting(context: Context): Boolean = !hasCustomGreeting(context) || customGreetingFile(context).delete()

private fun writeTempGreeting(
    temp: File,
    source: InputStream,
): File =
    source.use { input ->
        temp.outputStream().use { output ->
            input.copyTo(output, bufferSize = COPY_BUFFER)
            output.fd.sync()
        }
        temp
    }

private fun commitGreeting(
    temp: File,
    target: File,
    maxBytes: Long,
): Boolean =
    when {
        !temp.isFile || temp.length() <= 0L || temp.length() > maxBytes -> {
            temp.delete()
            false
        }

        else -> {
            temp.renameTo(target).also { ok -> if (!ok) temp.delete() }
        }
    }

private const val COPY_BUFFER = 8_192
