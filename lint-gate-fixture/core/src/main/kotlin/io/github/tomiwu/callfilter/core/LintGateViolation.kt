package io.github.tomiwu.callfilter.core

// Intentional CI gate sample: detekt must fail on this file.
fun lintGateBadVar(): Int {
    var count = 0
    count += 1
    return count
}
