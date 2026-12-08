package io.github.tomiwu.callfilter.app.audio

/**
 * The log line with the caller text that Vosk heard. Only a debug build gives a line, so the end-to-end
 * harness can read it. A release build never logs the text (ADR 0003: no transcript is kept).
 */
fun transcriptLogLine(
    debugBuild: Boolean,
    heard: String,
): String? = if (debugBuild && heard.isNotBlank()) "transcript: $heard" else null
