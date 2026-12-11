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
 *   (`> 50` in Customization, `> 100` in the customize row) stay false.
 * The object has no Android types, so a JVM unit test can check it.
 */
internal object ModdedAppGuard {
    const val MASKED_PACKAGE = "org.fossify.phone"

    /** Not above 50, so the `> 50` and `> 100` conditions stay false. */
    const val SAFE_RUN_COUNT = 2

    private const val COMMONS_CALLER = "org.fossify.commons.activities.BaseSimpleActivity"

    fun safeRunCount(count: Int): Int = count.coerceAtMost(SAFE_RUN_COUNT)

    /** The masked name for the Commons check, or null. [trace]: frame 0 is `getPackageName`, frame 1 its caller. */
    fun packageFor(trace: Array<StackTraceElement>): String? =
        MASKED_PACKAGE.takeIf { trace.getOrNull(1)?.className == COMMONS_CALLER }
}
