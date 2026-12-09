package io.github.tomiwu.callfilter.app.audio

import io.github.tomiwu.callfilter.app.logWarn
import kotlin.math.abs

/**
 * Edge: counts microphone reads and their peak level. It keeps numbers only, never audio.
 * Android gives an ordinary app silence (all-zero samples) while a call is active.
 * A run of only-zero reads is the sign of that rule, so the log must show it.
 * A full-scale read (issue #77) is logged once with its read number, so a test run can tell
 * which phase of the call (ring, answer, greeting, route change) the burst belongs to.
 */
class CaptureStats(
    private val label: String,
    private val warn: (String, String) -> Unit = ::logWarn,
) {
    private var reads = 0
    private var zeroReads = 0
    private var peak = 0
    private var fullScaleReads = 0
    private var firstFullScaleRead = 0

    fun add(
        chunk: ShortArray,
        count: Int,
    ) {
        val level = peakLevel(chunk, count)
        reads += 1
        zeroReads += oneIf(level == 0)
        peak = maxOf(peak, level)
        noteFullScale(level)
        noteSilence()
    }

    private fun noteSilence() {
        if (reads == SILENCE_CHECK_READS && silencedByPlatform()) {
            warn(label, "microphone gives only zeros, so Android silences capture in this call. ${summary()}")
        }
    }

    private fun noteFullScale(level: Int) {
        if (level >= FULL_SCALE) {
            fullScaleReads += 1
            if (fullScaleReads == 1) {
                firstFullScaleRead = reads
                warn(label, "full-scale read #$reads (level $level). ${summary()}")
            }
        }
    }

    fun silencedByPlatform(): Boolean = reads >= SILENCE_CHECK_READS && zeroReads == reads

    fun summary(): String = "reads=$reads zeroReads=$zeroReads peak=$peak${fullScaleSuffix()}"

    private fun fullScaleSuffix(): String =
        if (fullScaleReads == 0) "" else " fullScaleReads=$fullScaleReads firstFullScaleRead=$firstFullScaleRead"

    private companion object {
        const val SILENCE_CHECK_READS = 10
        const val FULL_SCALE = 32_767
    }
}

/** The peak level (largest absolute sample) of the first [count] samples of [chunk]. 0 when [count] is 0 or less. */
internal fun peakLevel(
    chunk: ShortArray,
    count: Int,
): Int = chunk.take(count.coerceAtLeast(0)).map(::absLevel).maxOrNull() ?: 0

private fun absLevel(sample: Short): Int = abs(sample.toInt())

internal fun oneIf(condition: Boolean): Int = if (condition) 1 else 0
