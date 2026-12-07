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
