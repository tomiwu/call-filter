package io.github.tomiwu.callfilter.core

private const val SIGN_SHIFT = 15
private const val EXPONENT_SHIFT = 10
private const val EXPONENT_MASK = 0x1F
private const val MANTISSA_MASK = 0x3FF
private const val EXPONENT_BIAS = 15
private const val EXPONENT_SPECIAL = 0x1F
private const val MANTISSA_SCALE = 1024.0
private const val SUBNORMAL_EXPONENT = -24

/** The value of the 16 low bits of [bits] as an IEEE 754 half-precision float. Exact in a double. */
fun halfToDouble(bits: Int): Double =
    halfMagnitude((bits shr EXPONENT_SHIFT) and EXPONENT_MASK, bits and MANTISSA_MASK).let { magnitude ->
        if ((bits shr SIGN_SHIFT) and 1 == 1) -magnitude else magnitude
    }

private fun halfMagnitude(
    exponent: Int,
    mantissa: Int,
): Double =
    when (exponent) {
        0 -> Math.scalb(mantissa.toDouble(), SUBNORMAL_EXPONENT)
        EXPONENT_SPECIAL -> specialValue(mantissa)
        else -> Math.scalb(1.0 + mantissa / MANTISSA_SCALE, exponent - EXPONENT_BIAS)
    }

private fun specialValue(mantissa: Int): Double = if (mantissa == 0) Double.POSITIVE_INFINITY else Double.NaN
