package io.github.tomiwu.callfilter.core

/** Edge port for a monotonic clock. The core reads elapsed time only through this port. */
fun interface ElapsedClockPort {
    fun nowMs(): Long
}
