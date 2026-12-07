package io.github.tomiwu.callfilter.core

/** Whether the incoming call is from a saved contact or an unknown number. */
sealed interface CallerKind {
    /** A number in the device contacts. This call is never screened. */
    data object Contact : CallerKind

    data class Unknown(
        val number: PhoneNumber,
    ) : CallerKind
}

fun callerKind(
    number: PhoneNumber,
    contacts: ContactsPort,
): CallerKind =
    when {
        contacts.isContact(number) -> CallerKind.Contact
        else -> CallerKind.Unknown(number)
    }
