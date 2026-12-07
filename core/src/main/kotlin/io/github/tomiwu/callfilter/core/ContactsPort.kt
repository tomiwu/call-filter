package io.github.tomiwu.callfilter.core

fun interface ContactsPort {
    fun isContact(number: PhoneNumber): Boolean
}

class InMemoryContactsPort(
    contactNumbers: Set<PhoneNumber>,
) : ContactsPort {
    private val contacts = contactNumbers.toSet()

    override fun isContact(number: PhoneNumber): Boolean = contacts.contains(number)
}

/** Device edge placeholder until a contacts content resolver ships in a later issue. */
class EmptyContactsPort : ContactsPort {
    override fun isContact(number: PhoneNumber): Boolean = false
}
