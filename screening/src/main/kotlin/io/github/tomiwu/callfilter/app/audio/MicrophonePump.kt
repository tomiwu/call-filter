package io.github.tomiwu.callfilter.app.audio

import io.github.tomiwu.callfilter.app.foldNullable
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

    @Volatile private var running = true

    @Volatile private var cancelled = false
    private val health = ReadHealth(badReadLimit)
    private val windows = WindowTracker(report)
    private val reader = thread(isDaemon = true, name = "mic-pump", block = ::pump)

    /** Copies the next samples into [into] and returns the count. 0 means no samples yet, below 0 means failure. */
    @Synchronized
    fun read(into: ShortArray): Int =
        if (cancelled) {
            CANCELLED
        } else {
            (pending ?: nextChunk()).foldNullable({ health.failure }) { chunk -> copyFrom(chunk, into) }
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

    private fun keepGoing(count: Int): Boolean =
        run {
            health.note(count)
            pauseAfterBadRead(count)
            running && health.withinLimit()
        }

    private fun pauseAfterBadRead(count: Int) {
        if (count <= 0 && running) Thread.sleep(badReadPauseMs)
    }

    private fun readOnce(): Int =
        ShortArray(chunkSamples).let { buffer ->
            runCatching { device.read(buffer) }.getOrDefault(READ_FAILED).also { count ->
                if (count > 0) chunks.addBounded(buffer.copyOf(count), maxChunks)
                windows.note(buffer, count)
            }
        }

    companion object {
        /** A read after [cancel]. */
        const val CANCELLED = -100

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
        peakLevel(buffer, count).let { level ->
            PumpWindow(
                reads + 1,
                zeroReads + oneIf(isSilentRead(count, level)),
                failedReads + oneIf(isFailedRead(count)),
                maxOf(peak, level),
            )
        }

    fun text(): String = "reads=$reads zeroReads=$zeroReads failedReads=$failedReads peak=$peak"
}

internal fun nextBadReads(
    badReads: Int,
    count: Int,
): Int = if (count > 0) 0 else badReads + 1

internal fun failureAfter(count: Int): Int = if (count > 0) 0 else count

private fun isSilentRead(
    count: Int,
    level: Int,
): Boolean = count > 0 && level == 0

private fun isFailedRead(count: Int): Boolean = count <= 0

/** The bad reads in a row and the last failure code. The pump thread writes them, [MicrophonePump.read] reads them. */
internal class ReadHealth(
    private val limit: Int,
) {
    @Volatile var failure = 0
        private set

    private var badReads = 0

    fun note(count: Int) {
        badReads = nextBadReads(badReads, count)
        failure = failureAfter(count)
    }

    fun withinLimit(): Boolean = badReads < limit
}

/** Counts the reads in [PumpWindow]s and reports each window of [WINDOW_READS] reads. */
internal class WindowTracker(
    private val report: (PumpWindow) -> Unit,
) {
    private var window = PumpWindow()

    fun note(
        buffer: ShortArray,
        count: Int,
    ) {
        window = window.add(buffer, count)
        if (window.reads >= WINDOW_READS) {
            report(window)
            window = PumpWindow()
        }
    }

    private companion object {
        const val WINDOW_READS = 10
    }
}
