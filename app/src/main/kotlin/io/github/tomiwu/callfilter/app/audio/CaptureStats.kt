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
        val level = (0 until count).maxOfOrNull { index -> abs(chunk[index].toInt()) } ?: 0
        reads += 1
        if (level == 0) zeroReads += 1
        peak = maxOf(peak, level)
        noteFullScale(level)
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
