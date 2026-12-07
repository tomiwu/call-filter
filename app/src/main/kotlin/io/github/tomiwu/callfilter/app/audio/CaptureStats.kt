package io.github.tomiwu.callfilter.app.audio

import io.github.tomiwu.callfilter.app.logWarn
import kotlin.math.abs

/**
 * Edge: counts microphone reads and their peak level. It keeps numbers only, never audio.
 * Android gives an ordinary app silence (all-zero samples) while a call is active.
 * A run of only-zero reads is the sign of that rule, so the log must show it.
 */
class CaptureStats(
    private val label: String,
    private val warn: (String, String) -> Unit = ::logWarn,
) {
    private var reads = 0
    private var zeroReads = 0
    private var peak = 0

    fun add(
        chunk: ShortArray,
        count: Int,
    ) {
        val level = (0 until count).maxOfOrNull { index -> abs(chunk[index].toInt()) } ?: 0
        reads += 1
        if (level == 0) zeroReads += 1
        peak = maxOf(peak, level)
        if (reads == SILENCE_CHECK_READS && silencedByPlatform()) {
            warn(label, "microphone gives only zeros, so Android silences capture in this call. ${summary()}")
        }
    }

    fun silencedByPlatform(): Boolean = reads >= SILENCE_CHECK_READS && zeroReads == reads

    fun summary(): String = "reads=$reads zeroReads=$zeroReads peak=$peak"

    private companion object {
        const val SILENCE_CHECK_READS = 10
    }
}
