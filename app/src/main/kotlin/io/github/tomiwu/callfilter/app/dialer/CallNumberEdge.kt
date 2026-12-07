package io.github.tomiwu.callfilter.app.dialer

import arrow.core.Either
import arrow.core.left
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.phoneNumber

fun dialHandleToPhoneNumber(handlePart: String?): Either<CallFilterError, PhoneNumber> =
    handlePart?.let { raw ->
        val candidate =
            when {
                raw.startsWith("+") -> raw
                else -> "+$raw"
            }
        phoneNumber(candidate)
    } ?: CallFilterError.InvalidPhoneNumber("missing").left()
