package io.github.tomiwu.callfilter.app.audio

import android.content.Context
import android.media.AudioRecord
import android.os.SystemClock
import io.github.tomiwu.callfilter.BuildConfig
import io.github.tomiwu.callfilter.app.logStep
import java.io.File
import java.io.InputStream

/**
 * Edge: a source of 16 kHz mono 16-bit PCM that the app reads into memory only.
 * It never writes audio. [read] fills [into] and returns the sample count.
 */
interface PcmSource : AutoCloseable {
    fun read(into: ShortArray): Int
}

/** One microphone device: reads PCM and can restart to drop old buffered samples. */
interface MicDevice : AutoCloseable {
    fun read(into: ShortArray): Int

    /**
     * Drops the samples in the capture buffer, so the next read starts at the present.
     * It must not stop and start the capture: during an active call Android refuses a new start.
     */
    fun discardBuffered()
}

/** The real microphone: one [AudioRecord]. */
class AudioRecordDevice(
    private val record: AudioRecord,
) : MicDevice {
    override fun read(into: ShortArray): Int = record.read(into, 0, into.size)

    override fun discardBuffered() {
        val scratch = ShortArray(DISCARD_CHUNK_SAMPLES)
        generateSequence { record.read(scratch, 0, scratch.size, AudioRecord.READ_NON_BLOCKING) }
            .take(MAX_DISCARD_READS)
            .takeWhile { count -> count > 0 }
            .forEach { _ -> }
    }

    override fun close() {
        record.stop()
        record.release()
    }
}

private const val DISCARD_CHUNK_SAMPLES = 1_600
private const val MAX_DISCARD_READS = 20

/**
 * One microphone for one call. The silence window and the listener both read from it through a [lease].
 * Two [AudioRecord] objects in one call is not allowed: Android gives the second one only zeros.
 * The device opens on the first [open] or read. The flow opens it before the answer, because Android refuses
 * a new capture start once the call is active. The owner of the call must call [close] when the call ends.
 */
class SharedMicrophone(
    private val openDevice: () -> MicDevice,
) : AutoCloseable {
    private var device: MicDevice? = null

    fun lease(): PcmSource = Lease()

    /** Opens the device when it is not open yet. A failure throws, and the next call tries again. */
    fun open() {
        active()
    }

    fun discardBuffered() {
        device?.discardBuffered()
    }

    override fun close() {
        device?.close()
        device = null
    }

    private fun active(): MicDevice = device ?: openDevice().also { opened -> device = opened }

    private inner class Lease : PcmSource {
        override fun read(into: ShortArray): Int = active().read(into)

        override fun close() = Unit
    }
}

/**
 * Debug builds only: the end-to-end test harness puts invented caller audio (raw 16 kHz mono 16-bit PCM)
 * at `files/e2e/<part>.pcm` with `adb shell run-as`, because the emulator gives an app no microphone audio
 * during a simulated call. Part `before` plays from the answer (the silence window). Part `after` plays from
 * the start of listening (after the greeting). A release build never reads these files.
 */
fun openPcmSource(
    context: Context,
    part: String,
    openMic: () -> PcmSource,
): PcmSource =
    e2eCallerFile(context, part)
        ?.let { file ->
            logStep("e2e", "caller audio '$part' from the test file (debug build), ${file.length()} bytes")
            FilePcmSource(file.inputStream())
        } ?: openMic()

private fun e2eCallerFile(
    context: Context,
    part: String,
): File? = File(context.filesDir, "e2e/$part.pcm").takeIf { file -> BuildConfig.DEBUG && file.isFile }

/** Plays a PCM stream at real-time speed, then silence. */
class FilePcmSource(
    private val input: InputStream,
) : PcmSource {
    private val startedAtMs = SystemClock.elapsedRealtime()
    private var served = 0L

    override fun read(into: ShortArray): Int =
        into.size.also {
            fill(into)
            served += into.size
            pace()
        }

    private fun fill(into: ShortArray) {
        val bytes = ByteArray(into.size * BYTES_PER_SAMPLE)
        val count = input.read(bytes).coerceAtLeast(0)
        into.fill(0)
        for (index in 0 until count / BYTES_PER_SAMPLE) {
            val low = bytes[index * BYTES_PER_SAMPLE].toInt() and BYTE_MASK
            val high = bytes[index * BYTES_PER_SAMPLE + 1].toInt()
            into[index] = ((high shl BITS_PER_BYTE) or low).toShort()
        }
    }

    private fun pace() {
        val waitMs = startedAtMs + served * MS_PER_SECOND / SAMPLE_RATE_HZ - SystemClock.elapsedRealtime()
        if (waitMs > 0) Thread.sleep(waitMs)
    }

    override fun close() {
        input.close()
    }

    private companion object {
        const val SAMPLE_RATE_HZ = 16_000L
        const val MS_PER_SECOND = 1_000L
        const val BYTES_PER_SAMPLE = 2
        const val BYTE_MASK = 0xFF
        const val BITS_PER_BYTE = 8
    }
}
