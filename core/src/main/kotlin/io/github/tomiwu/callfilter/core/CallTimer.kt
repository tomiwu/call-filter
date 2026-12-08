package io.github.tomiwu.callfilter.core

import java.util.Locale

private const val MS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L

/** Elapsed call time as `mm:ss`, or `h:mm:ss` from one hour. A call that is not connected shows `00:00`. */
fun callTimerText(
    connectedAtMs: Long,
    nowMs: Long,
): String =
    when {
        connectedAtMs <= 0 -> formatSeconds(0)
        else -> formatSeconds(maxOf(0L, nowMs - connectedAtMs) / MS_PER_SECOND)
    }

private fun formatSeconds(total: Long): String =
    when {
        total >= SECONDS_PER_HOUR -> {
            "%d:%02d:%02d".format(
                Locale.ROOT,
                total / SECONDS_PER_HOUR,
                total % SECONDS_PER_HOUR / SECONDS_PER_MINUTE,
                total % SECONDS_PER_MINUTE,
            )
        }

        else -> {
            "%02d:%02d".format(Locale.ROOT, total / SECONDS_PER_MINUTE, total % SECONDS_PER_MINUTE)
        }
    }
