package io.github.tomiwu.callfilter.core

fun interface ContactsPort {
    fun isContact(number: PhoneNumber): Boolean
}

/** In-memory contact set for unit tests and CI. Edge code uses the device provider later. */
class InMemoryContactsPort(
    contactNumbers: Set<PhoneNumber>,
) : ContactsPort {
    private val contacts: Set<String> = contactNumbers.map { it.e164 }.toSet()

    override fun isContact(number: PhoneNumber): Boolean = contacts.contains(number.e164)
}

fun callerKind(
    number: PhoneNumber,
    contacts: ContactsPort,
): CallerKind =
    if (contacts.isContact(number)) {
        CallerKind.Contact
    } else {
        CallerKind.Unknown(number)
    }
