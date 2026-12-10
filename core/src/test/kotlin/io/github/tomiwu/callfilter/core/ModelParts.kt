package io.github.tomiwu.callfilter.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Builds `callerclf.bin` bytes for tests, with the layout of `scripts/ml/clf_model.py`. Invented values only. */
data class ModelParts(
    val magic: String = "CCLF",
    val version: Int = 1,
    val hashBits: Int = 4,
    val seed: Int = SEED,
    val classes: List<String> = listOf("courier", "other"),
    val scale: List<Float> = listOf(0.5f, 0.25f),
    val bias: List<Float> = listOf(0.1f, -0.1f),
    val buckets: List<Int> = listOf(1, 5, 9),
    val idfBits: List<Int> = listOf(HALF_ONE, HALF_TWO, HALF_ONE),
    val weights: List<Byte> = listOf(10, -10, 20, -20, 30, -30),
) {
    companion object {
        const val SEED: Int = 0x811C9DC5.toInt()
        const val HALF_ONE: Int = 0x3C00
        const val HALF_TWO: Int = 0x4000
    }
}

fun modelBytes(parts: ModelParts = ModelParts()): ByteArray {
    val names = parts.classes.map { it.toByteArray(Charsets.UTF_8) }
    val size = 16 + names.sumOf { 1 + it.size } + 8 * parts.classes.size + 6 * parts.buckets.size + parts.weights.size
    val buf = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
    buf.put(parts.magic.toByteArray(Charsets.US_ASCII))
    buf.putShort(parts.version.toShort())
    buf.put(parts.hashBits.toByte())
    buf.put(parts.classes.size.toByte())
    buf.putInt(parts.seed)
    buf.putInt(parts.buckets.size)
    names.forEach { name ->
        buf.put(name.size.toByte())
        buf.put(name)
    }
    parts.scale.forEach { buf.putFloat(it) }
    parts.bias.forEach { buf.putFloat(it) }
    parts.buckets.forEach { buf.putInt(it) }
    parts.idfBits.forEach { buf.putShort(it.toShort()) }
    parts.weights.forEach { buf.put(it) }
    return buf.array()
}
