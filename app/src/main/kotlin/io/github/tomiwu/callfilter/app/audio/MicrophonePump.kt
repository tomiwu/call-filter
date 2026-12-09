package io.github.tomiwu.callfilter.app.audio

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Edge: reads one [MicDevice] without a break on its own thread and keeps the newest chunks in memory.
 * On the S9 (Android 17) the answer and the route change invalidate a capture record. Android restores it
 * only while a read is in progress. A record that nobody reads then stays dead (status -38).
 * So the pump reads from the ring until the end of the call, and the consumers take chunks from its queue.
 * Old chunks are dropped when more than [maxChunks] wait. The pump never writes audio anywhere.
 * A device that keeps failing makes [read] return the last error code, after [badReadLimit] reads in a row.
 */
class MicrophonePump(
    private val device: MicDevice,
    private val chunkSamples: Int = CHUNK_SAMPLES,
    private val maxChunks: Int = MAX_CHUNKS,
    private val badReadLimit: Int = BAD_READ_LIMIT,
    private val badReadPauseMs: Long = BAD_READ_PAUSE_MS,
    private val waitMs: Long = WAIT_MS,
    private val report: (PumpWindow) -> Unit = {},
) : AutoCloseable {
    private val chunks = LinkedBlockingQueue<ShortArray>()
    private var pending: ShortArray? = null
    private var pendingOffset = 0

    @Volatile private var failure = 0

    @Volatile private var running = true

    @Volatile private var cancelled = false
    private var window = PumpWindow()
    private val reader = thread(isDaemon = true, name = "mic-pump", block = ::pump)

    /** Copies the next samples into [into] and returns the count. 0 means no samples yet, below 0 means failure. */
    @Synchronized
    fun read(into: ShortArray): Int =
        if (cancelled) {
            CANCELLED
        } else {
            (pending ?: nextChunk())?.let { chunk -> copyFrom(chunk, into) } ?: failure
        }

    /** The call ended: every read from now on returns [CANCELLED] at once. The owner still calls [close]. */
    fun cancel() {
        cancelled = true
    }

    @Synchronized
    fun discardBuffered() {
        chunks.clear()
        pending = null
    }

    override fun close() {
        running = false
        device.close()
        reader.join(JOIN_MS)
    }

    private fun nextChunk(): ShortArray? =
        chunks.poll(waitMs, TimeUnit.MILLISECONDS)?.also { chunk ->
            pending = chunk
            pendingOffset = 0
        }

    private fun copyFrom(
        chunk: ShortArray,
        into: ShortArray,
    ): Int =
        minOf(chunk.size - pendingOffset, into.size).also { count ->
            chunk.copyInto(into, 0, pendingOffset, pendingOffset + count)
            pendingOffset += count
            if (pendingOffset >= chunk.size) pending = null
        }

    private fun pump() {
        generateSequence { readOnce() }
            .takeWhile { count -> keepGoing(count) }
            .forEach { _ -> }
    }

    private var badReads = 0

    private fun keepGoing(count: Int): Boolean =
        run {
            badReads = if (count > 0) 0 else badReads + 1
            failure = if (count > 0) 0 else count
            if (count <= 0 && running) Thread.sleep(badReadPauseMs)
            running && badReads < badReadLimit
        }

    private fun readOnce(): Int =
        ShortArray(chunkSamples).let { buffer ->
            runCatching { device.read(buffer) }.getOrDefault(READ_FAILED).also { count ->
                if (count > 0) chunks.addBounded(buffer.copyOf(count), maxChunks)
                noteWindow(buffer, count)
            }
        }

    private fun noteWindow(
        buffer: ShortArray,
        count: Int,
    ) {
        window = window.add(buffer, count)
        if (window.reads >= WINDOW_READS) {
            report(window)
            window = PumpWindow()
        }
    }

    companion object {
        /** A read after [cancel]. */
        const val CANCELLED = -100
        private const val WINDOW_READS = 10

        private const val CHUNK_SAMPLES = 1_600
        private const val MAX_CHUNKS = 50
        private const val BAD_READ_LIMIT = 50
        private const val BAD_READ_PAUSE_MS = 20L
        private const val WAIT_MS = 1_000L
        private const val JOIN_MS = 1_000L
        private const val READ_FAILED = -1
    }
}

private fun LinkedBlockingQueue<ShortArray>.addBounded(
    chunk: ShortArray,
    max: Int,
) {
    add(chunk)
    while (size > max) poll()
}

/** Numbers for about one second of pump reads: read count, reads with only zeros, failed reads, peak. No audio. */
data class PumpWindow(
    val reads: Int = 0,
    val zeroReads: Int = 0,
    val failedReads: Int = 0,
    val peak: Int = 0,
) {
    fun add(
        buffer: ShortArray,
        count: Int,
    ): PumpWindow =
        (0 until count.coerceAtLeast(0)).maxOfOrNull { index -> kotlin.math.abs(buffer[index].toInt()) }.let { level ->
            PumpWindow(
                reads + 1,
                zeroReads + if (count > 0 && level == 0) 1 else 0,
                failedReads + if (count <= 0) 1 else 0,
                maxOf(peak, level ?: 0),
            )
        }

    fun text(): String = "reads=$reads zeroReads=$zeroReads failedReads=$failedReads peak=$peak"
}
