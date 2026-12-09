package io.github.tomiwu.callfilter.app.audio

import android.content.Context
import java.io.File
import java.io.InputStream

const val CUSTOM_GREETING_FILE_NAME = "greeting.wav"

fun customGreetingFile(context: Context): File = File(context.filesDir, CUSTOM_GREETING_FILE_NAME)

fun hasCustomGreeting(context: Context): Boolean = greetingStored(customGreetingFile(context))

fun replaceCustomGreeting(
    context: Context,
    source: InputStream,
    maxBytes: Long,
): Boolean =
    writeTempGreeting(File(context.filesDir, "$CUSTOM_GREETING_FILE_NAME.tmp"), source)
        .let { temp -> commitGreeting(temp, customGreetingFile(context), maxBytes) }

fun clearCustomGreeting(context: Context): Boolean = greetingCleared(customGreetingFile(context))
