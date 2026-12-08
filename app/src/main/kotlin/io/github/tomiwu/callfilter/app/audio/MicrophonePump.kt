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
) : AutoCloseable {
    private val chunks = LinkedBlockingQueue<ShortArray>()
    private var pending: ShortArray? = null
    private var pendingOffset = 0

    @Volatile private var failure = 0

    @Volatile private var running = true
    private val reader = thread(isDaemon = true, name = "mic-pump", block = ::pump)

    /** Copies the next samples into [into] and returns the count. 0 means no samples yet, below 0 means failure. */
    @Synchronized
    fun read(into: ShortArray): Int = (pending ?: nextChunk())?.let { chunk -> copyFrom(chunk, into) } ?: failure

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
                if (count > 0) enqueue(buffer.copyOf(count))
            }
        }

    private fun enqueue(chunk: ShortArray) {
        chunks.add(chunk)
        while (chunks.size > maxChunks) chunks.poll()
    }

    private companion object {
        const val CHUNK_SAMPLES = 1_600
        const val MAX_CHUNKS = 50
        const val BAD_READ_LIMIT = 50
        const val BAD_READ_PAUSE_MS = 20L
        const val WAIT_MS = 1_000L
        const val JOIN_MS = 1_000L
        const val READ_FAILED = -1
    }
}
