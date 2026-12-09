package io.github.tomiwu.callfilter.app.contacts

import android.Manifest
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract
import arrow.core.getOrElse
import io.github.tomiwu.callfilter.app.foldNullable
import io.github.tomiwu.callfilter.app.permissionGranted
import io.github.tomiwu.callfilter.core.ContactsPort
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.catching

/** Edge: the cursor of the phone lookup of the device contacts for one number and one column. Null when none. */
internal typealias PhoneLookup = (number: String, column: String) -> Cursor?

private fun Context.phoneLookup(
    number: String,
    column: String,
): Cursor? =
    contentResolver.query(
        Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
        arrayOf(column),
        null,
        null,
        null,
    )

private fun Context.readContactsGranted(): Boolean = permissionGranted(Manifest.permission.READ_CONTACTS)

/**
 * Edge: looks up a number in the device contacts. Returns false when the permission is missing
 * or when the lookup fails, so the call is treated as unknown.
 */
class DeviceContactsPort internal constructor(
    private val permitted: () -> Boolean,
    private val lookup: PhoneLookup,
) : ContactsPort {
    constructor(context: Context) : this(context::readContactsGranted, context::phoneLookup)

    override fun isContact(number: PhoneNumber): Boolean =
        permitted() &&
            catching(
                "contacts lookup",
            ) { hasRows(lookup(number.e164, ContactsContract.PhoneLookup._ID)) }.getOrElse { false }
}

internal fun hasRows(cursor: Cursor?): Boolean = cursor.rowCount() > 0

private fun Cursor?.rowCount(): Int = use { it?.count ?: 0 }

/** Edge: looks up the display name of a contact. Returns an empty text when there is none. */
class ContactNameLookup internal constructor(
    private val permitted: () -> Boolean,
    private val lookup: PhoneLookup,
) {
    constructor(context: Context) : this(context::readContactsGranted, context::phoneLookup)

    fun displayName(number: String): String =
        if (number.isNotBlank() && permitted()) {
            catching("contact name lookup") {
                firstName(lookup(number, ContactsContract.PhoneLookup.DISPLAY_NAME))
            }.getOrElse { "" }
        } else {
            ""
        }
}

internal fun firstName(cursor: Cursor?): String = cursor.foldNullable({ "" }) { open -> open.use(Cursor::firstText) }

private fun Cursor.firstText(): String = if (moveToFirst()) getString(0).orEmpty() else ""
