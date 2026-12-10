package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.flatMap
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val FLOAT_BYTES = 4
private const val BUCKET_BYTES = 4
private const val IDF_BYTES = 2
private const val FLOAT_TABLES = 2

/** Where each table starts, from the start [scale] of the tables, for [classes] classes and [features] features. */
private class Offsets(
    val scale: Int,
    val classes: Int,
    val features: Int,
) {
    val bias: Int get() = scale + classes * FLOAT_BYTES
    val buckets: Int get() = bias + classes * FLOAT_BYTES
    val idf: Int get() = buckets + features * BUCKET_BYTES
    val weights: Int get() = idf + features * IDF_BYTES
}

internal fun validateSize(
    data: ByteArray,
    header: Header,
    tablesStart: Int,
): Either<CallFilterError, Unit> =
    check(data.size.toLong() == expectedSize(header, tablesStart), "size ${data.size} does not match the header")

private fun expectedSize(
    header: Header,
    tablesStart: Int,
): Long =
    tablesStart.toLong() + FLOAT_TABLES.toLong() * header.classCount * FLOAT_BYTES +
        header.featureCount.toLong() * (BUCKET_BYTES + IDF_BYTES + header.classCount)

/** The tables of a file whose size was checked. */
internal fun tablesOf(
    data: ByteArray,
    header: Header,
    tablesStart: Int,
): NgramTables =
    Offsets(tablesStart, header.classCount, header.featureCount).let { at ->
        ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).let { buffer ->
            NgramTables(
                scale = floats(buffer, at.scale, at.classes),
                bias = floats(buffer, at.bias, at.classes),
                buckets = ints(buffer, at.buckets, at.features),
                idf = halves(buffer, at.idf, at.features),
                weights = data.copyOfRange(at.weights, at.weights + at.features * at.classes),
            )
        }
    }

private fun floats(
    buffer: ByteBuffer,
    start: Int,
    count: Int,
): DoubleArray = DoubleArray(count) { buffer.getFloat(start + it * FLOAT_BYTES).toDouble() }

private fun ints(
    buffer: ByteBuffer,
    start: Int,
    count: Int,
): IntArray = IntArray(count) { buffer.getInt(start + it * BUCKET_BYTES) }

private fun halves(
    buffer: ByteBuffer,
    start: Int,
    count: Int,
): DoubleArray = DoubleArray(count) { halfToDouble(buffer.getShort(start + it * IDF_BYTES).toInt().unsignedShort()) }

/** The numbers must be usable: finite values, and buckets that are ascending and inside the hash space. */
internal fun validateTables(
    tables: NgramTables,
    hashBits: Int,
): Either<CallFilterError, NgramTables> =
    firstFailure(
        tables.buckets.isStrictlyAscending() to "buckets are not ascending",
        tables.buckets.inside(0 until (1 shl hashBits)) to "bucket outside the hash space",
        (tables.scale + tables.bias + tables.idf).all(Double::isFinite) to "scale, bias or idf is not finite",
    ).map { tables }

private fun IntArray.isStrictlyAscending(): Boolean = asList().zipWithNext { a, b -> a < b }.all { it }

private fun IntArray.inside(range: IntRange): Boolean = all(range::contains)
