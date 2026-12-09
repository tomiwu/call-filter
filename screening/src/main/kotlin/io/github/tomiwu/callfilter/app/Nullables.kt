package io.github.tomiwu.callfilter.app

/**
 * Edge: a null from the platform is handled here once, in one small unit that has a test.
 * The callers then have no branch of their own.
 */
internal fun <A : Any, B> A?.foldNullable(
    ifNull: () -> B,
    ifPresent: (A) -> B,
): B = if (this == null) ifNull() else ifPresent(this)

internal fun <A : Any> A?.ifPresent(action: (A) -> Unit) {
    if (this != null) action(this)
}
