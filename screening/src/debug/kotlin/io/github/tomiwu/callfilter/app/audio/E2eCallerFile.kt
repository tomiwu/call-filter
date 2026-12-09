package io.github.tomiwu.callfilter.app.audio

import java.io.File

/** Debug builds only: the test file for one part of the caller audio, or null when the harness put none. */
internal fun e2eCallerFile(
    filesDir: File,
    part: String,
): File? = File(filesDir, "e2e/$part.pcm").takeIf { file -> file.isFile }
