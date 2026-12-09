package io.github.tomiwu.callfilter.app.audio

import java.io.File
import java.io.InputStream

internal fun greetingStored(file: File): Boolean = file.isFile && file.length() > 0L

internal fun greetingCleared(file: File): Boolean = !greetingStored(file) || file.delete()

internal fun writeTempGreeting(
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

internal fun commitGreeting(
    temp: File,
    target: File,
    maxBytes: Long,
): Boolean = if (greetingAcceptable(temp, maxBytes)) install(temp, target) else discard(temp)

private fun greetingAcceptable(
    temp: File,
    maxBytes: Long,
): Boolean = temp.isFile && sizeInRange(temp.length(), maxBytes)

private fun sizeInRange(
    length: Long,
    maxBytes: Long,
): Boolean = length in 1..maxBytes

private fun install(
    temp: File,
    target: File,
): Boolean = temp.renameTo(target).also { installed -> if (!installed) temp.delete() }

private fun discard(temp: File): Boolean = false.also { temp.delete() }

private const val COPY_BUFFER = 8_192
