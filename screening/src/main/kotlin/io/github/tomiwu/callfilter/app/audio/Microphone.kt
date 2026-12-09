package io.github.tomiwu.callfilter.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord

private const val SAMPLE_RATE_HZ = 16_000
private const val CHUNK_SAMPLES = 1_600
private const val BYTES_PER_SAMPLE = 2
private const val BUFFER_CHUNKS = 4

// Value of the VOICE_RECOGNITION audio source. The class that declares it is on the detekt deny list.
private const val AUDIO_SOURCE_VOICE_RECOGNITION = 6

/** Edge: opens the one call microphone (16 kHz mono 16-bit) and starts it. Needs the RECORD_AUDIO permission. */
@SuppressLint("MissingPermission", "WrongConstant")
fun startedMicrophone(): MicDevice =
    AudioFormat
        .Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .setSampleRate(SAMPLE_RATE_HZ)
        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
        .build()
        .let { format ->
            val minBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE_HZ, format.channelMask, format.encoding)
            AudioRecord
                .Builder()
                .setAudioSource(AUDIO_SOURCE_VOICE_RECOGNITION)
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(minBytes, CHUNK_SAMPLES * BYTES_PER_SAMPLE * BUFFER_CHUNKS))
                .build()
        }.also(::startOrRelease)
        .let(::AudioRecordDevice)

/** A start can fail without an exception: the record then stays stopped and every read returns 0. */
private fun startOrRelease(record: AudioRecord) {
    record.startRecording()
    releaseUnlessStarted(isRecording(record.recordingState), record::release)
}

internal fun isRecording(recordingState: Int): Boolean = recordingState == AudioRecord.RECORDSTATE_RECORDING

/** Releases the record and fails when it did not start. The callers catch the failure. */
internal fun releaseUnlessStarted(
    started: Boolean,
    release: () -> Unit,
) {
    if (!started) release()
    check(started) { "AudioRecord did not start" }
}
