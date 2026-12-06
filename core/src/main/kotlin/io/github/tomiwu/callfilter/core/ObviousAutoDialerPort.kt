package io.github.tomiwu.callfilter.core

/**
 * Edge port: classifies live early speech as an obvious auto-dialer or not.
 * Core never reads audio; edges map microphone cues to [RemoteSpeechPattern].
 */
fun interface ObviousAutoDialerPort {
    fun classify(cues: EarlySpeechCues): RemoteSpeechPattern
}

/** Invented cues from the audio edge. Tests use [RemoteSpeechPattern] on events directly. */
data class EarlySpeechCues(
    val energyVariance: Double,
    val onsetLatencyMs: Long,
)
