package io.github.tomiwu.callfilter.app.audio

import android.content.Context
import android.media.AudioRecord
import android.os.SystemClock
import io.github.tomiwu.callfilter.app.foldNullable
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

/** One microphone device: reads PCM. */
interface MicDevice : AutoCloseable {
    fun read(into: ShortArray): Int

    /** True when Android silences this capture (all zeros by policy). Null when the platform does not tell. */
    fun silenced(): Boolean? = null
}

/** The real microphone: one [AudioRecord]. */
class AudioRecordDevice(
    private val record: AudioRecord,
) : MicDevice {
    override fun read(into: ShortArray): Int = record.read(into, 0, into.size)

    override fun silenced(): Boolean? =
        record.activeRecordingConfiguration.foldNullable({
            null
        }) { config -> config.isClientSilenced }

    override fun close() {
        record.stop()
        record.release()
    }
}

/**
 * One microphone for one call. The silence window and the listener both read from it through a [lease].
 * Two [AudioRecord] objects in one call is not allowed: Android gives the second one only zeros.
 * The device opens on the first [open] or read. The flow opens it before the answer, because Android refuses
 * a new capture start once the call is active. A [MicrophonePump] then reads it without a break, so the
 * record is never idle when the answer and the route change invalidate it. Android restores a record only
 * while it is read at that moment. The owner of the call must call [close] when the call ends.
 */
class SharedMicrophone(
    private val openDevice: () -> MicDevice,
    private val report: (MicDevice, PumpWindow) -> Unit = { _, _ -> },
) : AutoCloseable {
    private var pump: MicrophonePump? = null

    fun lease(): PcmSource = Lease()

    /** Opens the device when it is not open yet. A failure throws, and the next call tries again. */
    fun open() {
        active()
    }

    /** Drops the samples that the pump kept while nobody listened, so the next read starts at the present. */
    fun discardBuffered() {
        pump?.discardBuffered()
    }

    /** The call ended: reads stop at once with [MicrophonePump.CANCELLED], so the screening flow ends. */
    fun cancel() {
        pump?.cancel()
    }

    override fun close() {
        pump?.close()
        pump = null
    }

    private fun active(): MicrophonePump =
        pump ?: openDevice().let { device ->
            MicrophonePump(device) { window -> report(device, window) }.also { opened -> pump = opened }
        }

    private inner class Lease : PcmSource {
        override fun read(into: ShortArray): Int = active().read(into)

        override fun close() = Unit
    }
}

/**
 * Debug builds only: the end-to-end test harness puts invented caller audio (raw 16 kHz mono 16-bit PCM)
 * at `files/e2e/<part>.pcm` with `adb shell run-as`, because the emulator gives an app no microphone audio
 * during a simulated call. Part `before` plays from the answer (the silence window). Part `after` plays from
 * the start of listening (after the greeting). A release build never reads these files:
 * [e2eCallerFile] is in `src/debug` and `src/release`, and the release one always gives no file.
 */
fun openPcmSource(
    context: Context,
    part: String,
    openMic: () -> PcmSource,
): PcmSource =
    e2eCallerFile(context.filesDir, part)
        ?.let { file ->
            logStep("e2e", "caller audio '$part' from the test file (debug build), ${file.length()} bytes")
            FilePcmSource(file.inputStream())
        } ?: openMic()

/** Plays a PCM stream at real-time speed, then silence. */
class FilePcmSource internal constructor(
    private val input: InputStream,
    private val clockMs: () -> Long,
    private val sleepMs: (Long) -> Unit,
) : PcmSource {
    constructor(input: InputStream) : this(input, SystemClock::elapsedRealtime, Thread::sleep)

    private val startedAtMs = clockMs()
    private var served = 0L

    override fun read(into: ShortArray): Int =
        into.size.also {
            fill(into)
            served += into.size
            pace()
        }

    private fun fill(into: ShortArray) {
        val bytes = ByteArray(into.size * BYTES_PER_SAMPLE)
        decodePcm16(bytes, input.read(bytes).coerceAtLeast(0), into)
    }

    private fun pace() {
        sleepMs(maxOf(0L, startedAtMs + served * MS_PER_SECOND / SAMPLE_RATE_HZ - clockMs()))
    }

    override fun close() {
        input.close()
    }

    private companion object {
        const val SAMPLE_RATE_HZ = 16_000L
        const val MS_PER_SECOND = 1_000L
    }
}

private const val BYTES_PER_SAMPLE = 2
private const val BYTE_MASK = 0xFF
private const val BITS_PER_BYTE = 8

/** Decodes [count] bytes of little-endian 16-bit PCM into [into]. The rest of [into] becomes silence. */
internal fun decodePcm16(
    bytes: ByteArray,
    count: Int,
    into: ShortArray,
) {
    into.fill(0)
    for (index in 0 until count / BYTES_PER_SAMPLE) {
        val low = bytes[index * BYTES_PER_SAMPLE].toInt() and BYTE_MASK
        val high = bytes[index * BYTES_PER_SAMPLE + 1].toInt()
        into[index] = ((high shl BITS_PER_BYTE) or low).toShort()
    }
}
