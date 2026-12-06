package io.github.tomiwu.callfilter.core

import arrow.core.Either

/**
 * Runs [block] and changes an exception into [CallFilterError.Unexpected].
 * This file is on the allow list for `catch`. Other core code uses this function.
 */
fun <A> catching(
    operation: String,
    block: () -> A,
): Either<CallFilterError, A> =
    Either.catch(block).mapLeft { cause ->
        CallFilterError.Unexpected(operation, cause.message ?: cause.javaClass.simpleName)
    }
