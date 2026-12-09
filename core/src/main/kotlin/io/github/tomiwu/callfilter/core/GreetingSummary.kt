package io.github.tomiwu.callfilter.core

private const val MILLIS_PER_SECOND = 1_000L
private const val MILLIS_PER_TENTH = 100L

/** Seconds with one decimal, for example `3.2 s`. The decimal point does not depend on the locale. */
fun formatDuration(millis: Long): String =
    "${millis / MILLIS_PER_SECOND}.${millis % MILLIS_PER_SECOND / MILLIS_PER_TENTH} s"

/**
 * The text of the "Greeting" row: the name that the owner imported and the length.
 * A file that was put on the device by hand has no stored name, so the file name is shown.
 * A length of zero or less means that the length is unknown.
 */
fun greetingSummary(
    storedName: String,
    fileName: String,
    durationMillis: Long,
): String =
    storedName.ifBlank { fileName }.let { name ->
        if (durationMillis > 0) "$name (${formatDuration(durationMillis)})" else name
    }
