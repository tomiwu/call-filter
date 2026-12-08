package io.github.tomiwu.callfilter.app.dialer

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.telecom.TelecomManager
import arrow.core.Either
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.DialString
import io.github.tomiwu.callfilter.core.catching

/**
 * Edge: places an outgoing call through Telecom. The caller must hold the CALL_PHONE permission.
 * An outgoing call is never screened. The log line holds no number.
 */
@SuppressLint("MissingPermission")
fun placeOutgoingCall(
    context: Context,
    dial: DialString,
): Either<CallFilterError, Unit> =
    catching("place call") {
        context
            .getSystemService(TelecomManager::class.java)
            .placeCall(Uri.fromParts("tel", dial.value, null), Bundle())
    }.onRight { logStep("dial", "placed") }

/** Edge: the number of a contact that the user picked, or an empty text. The pick grants read access to [uri]. */
fun pickedPhoneNumber(
    context: Context,
    uri: Uri,
): String =
    context.contentResolver
        .query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)
        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else "" }
        .orEmpty()
