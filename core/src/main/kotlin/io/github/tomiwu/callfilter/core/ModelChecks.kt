package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.firstOrNone
import arrow.core.left
import arrow.core.right

internal fun corrupt(reason: String): CallFilterError = CallFilterError.InvalidModelFile(reason)

internal fun check(
    holds: Boolean,
    reason: String,
): Either<CallFilterError, Unit> = if (holds) Unit.right() else corrupt(reason).left()

/** The reason of the first check that fails, or [Unit] when all hold. */
internal fun firstFailure(vararg checks: Pair<Boolean, String>): Either<CallFilterError, Unit> =
    checks
        .asList()
        .firstOrNone { (holds, _) ->
            !holds
        }.fold({ Unit.right() }, { (_, reason) -> corrupt(reason).left() })
