package io.github.tomiwu.callfilter.screening

import arrow.core.Either
import arrow.core.left
import io.github.tomiwu.callfilter.app.foldNullable
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.phoneNumber

fun dialHandleToPhoneNumber(handlePart: String?): Either<CallFilterError, PhoneNumber> =
    handlePart.foldNullable({ CallFilterError.InvalidPhoneNumber("missing").left() }) { raw ->
        phoneNumber(withPlus(raw))
    }

private fun withPlus(raw: String): String = if (raw.startsWith("+")) raw else "+$raw"
