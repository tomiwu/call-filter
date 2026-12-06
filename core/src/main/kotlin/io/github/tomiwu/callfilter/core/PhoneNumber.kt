package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right

/** E.164-style dial string for an unknown caller. No audio or contact metadata. */
data class PhoneNumber(
    val e164: String,
)

private val e164Body = Regex("^\\+[0-9]{7,15}$")

/** Parses [raw] into a [PhoneNumber], or returns [CallFilterError.InvalidPhoneNumber]. */
fun phoneNumber(raw: String): Either<CallFilterError, PhoneNumber> =
    when {
        e164Body.matches(raw) -> PhoneNumber(raw).right()
        else -> CallFilterError.InvalidPhoneNumber(raw).left()
    }
