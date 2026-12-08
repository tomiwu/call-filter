package io.github.tomiwu.callfilter.app.contacts

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import arrow.core.getOrElse
import io.github.tomiwu.callfilter.core.ContactsPort
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.catching

/**
 * Edge: looks up a number in the device contacts. Returns false when the permission is missing
 * or when the lookup fails, so the call is treated as unknown.
 */
class DeviceContactsPort(
    private val context: Context,
) : ContactsPort {
    override fun isContact(number: PhoneNumber): Boolean =
        hasPermission() &&
            catching("contacts lookup") { lookup(context.contentResolver, number.e164) }
                .fold({ false }, { found -> found })

    private fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    private fun lookup(
        resolver: ContentResolver,
        e164: String,
    ): Boolean =
        resolver
            .query(
                Uri.withAppendedPath(
                    ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                    Uri.encode(e164),
                ),
                arrayOf(ContactsContract.PhoneLookup._ID),
                null,
                null,
                null,
            )?.use { cursor -> cursor.count > 0 }
            ?: false
}

/** Edge: looks up the display name of a contact. Returns an empty text when there is none. */
class ContactNameLookup(
    private val context: Context,
) {
    fun displayName(number: String): String =
        if (number.isNotBlank() && hasPermission()) {
            catching("contact name lookup") { query(context.contentResolver, number) }.getOrElse { "" }
        } else {
            ""
        }

    private fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    private fun query(
        resolver: ContentResolver,
        number: String,
    ): String =
        resolver
            .query(
                Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else "" }
            .orEmpty()
}
