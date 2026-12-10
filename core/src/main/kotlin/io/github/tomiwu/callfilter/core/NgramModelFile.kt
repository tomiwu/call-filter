package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.flatMap
import java.nio.ByteBuffer
import java.nio.ByteOrder

/*
 * The layout of `callerclf.bin`, version 1, little endian. `scripts/ml/clf_model.py` writes it.
 *
 *   4 bytes   magic "CCLF"
 *   u16       version = 1
 *   u8        hash_bits
 *   u8        class count K
 *   u32       seed
 *   u32       feature count F
 *   K times   u8 length, UTF-8 name
 *   K * f32   scale of each class
 *   K * f32   bias of each class
 *   F * u32   bucket numbers, ascending
 *   F * f16   idf of each bucket
 *   F * K * i8  weights, feature after feature
 */

private const val MAGIC = "CCLF"
private const val VERSION = 1
private const val MIN_CLASSES = 2
private const val MIN_HASH_BITS = 1
private const val MAX_HASH_BITS = 24
private const val BYTE_MASK = 0xFF
private const val SHORT_MASK = 0xFFFF
internal const val HEADER_SIZE = 16
private const val VERSION_OFFSET = 4
private const val HASH_BITS_OFFSET = 6
private const val CLASS_COUNT_OFFSET = 7
private const val SEED_OFFSET = 8
private const val FEATURE_COUNT_OFFSET = 12
private val HASH_BITS_RANGE = MIN_HASH_BITS..MAX_HASH_BITS

internal data class Header(
    val magic: String,
    val version: Int,
    val hashBits: Int,
    val classCount: Int,
    val seed: Int,
    val featureCount: Int,
)

/**
 * Reads [data] as `callerclf.bin`. A file that is too short, has a wrong header, a wrong size, unknown classes,
 * or numbers that are not valid gives [CallFilterError.InvalidModelFile]. This function does not throw.
 */
fun parseNgramModel(data: ByteArray): Either<CallFilterError, NgramModel> =
    readHeader(data).flatMap { header ->
        readNames(data, header).flatMap { names -> readModel(data, header, names) }
    }

private fun readHeader(data: ByteArray): Either<CallFilterError, Header> =
    check(data.size >= HEADER_SIZE, "file is too short").flatMap { validateHeader(headerOf(data)) }

private fun headerOf(data: ByteArray): Header =
    ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).let { buffer ->
        Header(
            magic = String(data, 0, MAGIC.length, Charsets.US_ASCII),
            version = buffer.getShort(VERSION_OFFSET).toInt() and SHORT_MASK,
            hashBits = buffer.get(HASH_BITS_OFFSET).toInt() and BYTE_MASK,
            classCount = buffer.get(CLASS_COUNT_OFFSET).toInt() and BYTE_MASK,
            seed = buffer.getInt(SEED_OFFSET),
            featureCount = buffer.getInt(FEATURE_COUNT_OFFSET),
        )
    }

private fun validateHeader(header: Header): Either<CallFilterError, Header> =
    validateIdentity(header).flatMap { validateShape(header) }.map { header }

private fun validateIdentity(header: Header): Either<CallFilterError, Unit> =
    firstFailure(
        (header.magic == MAGIC) to "bad magic",
        (header.version == VERSION) to "unknown version ${header.version}",
    )

private fun Int.isHashBits(): Boolean = this in HASH_BITS_RANGE

private fun validateShape(header: Header): Either<CallFilterError, Unit> =
    firstFailure(
        header.hashBits.isHashBits() to "hash bits ${header.hashBits} out of range",
        (header.classCount >= MIN_CLASSES) to "fewer than $MIN_CLASSES classes",
        (header.featureCount >= 0) to "feature count is too large",
    )

private fun readModel(
    data: ByteArray,
    header: Header,
    names: Names,
): Either<CallFilterError, NgramModel> =
    categoriesOf(names).let { categories ->
        validateClasses(names, categories)
            .flatMap { validateSize(data, header, names.end) }
            .flatMap { validateTables(tablesOf(data, header, names.end), header.hashBits) }
            .map { tables -> NgramModel(categories, header.seed, header.hashBits, tables) }
    }

internal fun Int.unsignedShort(): Int = this and SHORT_MASK
