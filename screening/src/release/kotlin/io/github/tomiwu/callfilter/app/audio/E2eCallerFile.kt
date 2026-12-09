package io.github.tomiwu.callfilter.app.audio

import java.io.File

/** Release builds: there is no test seam. The app never reads a test file. */
@Suppress("UNUSED_PARAMETER", "UnusedParameter", "FunctionOnlyReturningConstant")
internal fun e2eCallerFile(
    filesDir: File,
    part: String,
): File? = null
