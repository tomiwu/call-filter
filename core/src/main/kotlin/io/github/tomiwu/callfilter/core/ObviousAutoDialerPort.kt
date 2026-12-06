package io.github.tomiwu.callfilter.core

fun interface ObviousAutoDialerPort {
    fun classify(cues: EarlySpeechCues): RemoteSpeechPattern
}

data class EarlySpeechCues(
    val energyVariance: Double,
    val onsetLatencyMs: Long,
)
