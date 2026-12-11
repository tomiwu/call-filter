// SPDX-License-Identifier: GPL-3.0-only
package org.fossify.phone.helpers

import android.content.Context
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.helpers.SIDELOADING_FALSE

/** The Commons "fake version" and sideloading dialogs must never show. Call it in `Application.onCreate`. */
internal fun Context.silenceCommonsAppChecks() = baseConfig.run {
    appRunCount = ModdedAppGuard.safeRunCount(appRunCount)
    appSideloadingStatus = SIDELOADING_FALSE
}

/**
 * Keeps the Fossify Commons "fake version" dialog away (issue #106).
 *
 * Commons `BaseSimpleActivity.onCreate` shows the dialog when the package name does not start with
 * `org.fossify.` and either `appRunCount % 100 == 0` or `(0..50).random() == 10` (about 1 start in 51).
 * Our package is `io.github.tomiwu.callfilter`. The random branch has no switch, so we do two things:
 * - `SimpleActivity` shows a Fossify package name to that one caller, and only while `onCreate` runs.
 * - `CallFilterApplication` caps the run count, so the other Commons conditions
 *   (`% 100 == 0`, `> 50` in Customization, `> 100` in the customize row) stay false.
 * The object has no Android types, so a JVM unit test can check it.
 */
internal object ModdedAppGuard {
    const val MASKED_PACKAGE = "org.fossify.phone"

    /** Above 0 (the first-run work of Commons uses 0), not a multiple of 100, not above 50. */
    const val SAFE_RUN_COUNT = 2

    private const val COMMONS_CALLER = "org.fossify.commons.activities.BaseSimpleActivity"

    fun safeRunCount(count: Int): Int = count.coerceAtMost(SAFE_RUN_COUNT)

    /** The masked name for the Commons check, or null when the caller needs the real name. */
    fun packageFor(callerClass: String?): String? = MASKED_PACKAGE.takeIf { callerClass == COMMONS_CALLER }

    /** Frame 0 is the own `getPackageName`. Frame 1 is its caller. */
    fun callerClass(trace: Array<StackTraceElement>): String? = trace.getOrNull(1)?.className
}
