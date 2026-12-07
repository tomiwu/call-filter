package io.github.tomiwu.callfilter.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ContactsPortTest {
    private val inventedContact = PhoneNumber("+48111000001")
    private val inventedUnknown = PhoneNumber("+48111000002")

    @Test
    fun `in-memory fake reports contact only for seeded invented numbers`() {
        val contacts = InMemoryContactsPort(setOf(inventedContact))
        assertTrue(contacts.isContact(inventedContact))
        assertFalse(contacts.isContact(inventedUnknown))
    }

    @Test
    fun `callerKind is Contact when the port knows the invented number`() {
        val contacts = InMemoryContactsPort(setOf(inventedContact))
        assertEquals(CallerKind.Contact, callerKind(inventedContact, contacts))
    }

    @Test
    fun `callerKind is Unknown when the port does not know the invented number`() {
        val contacts = InMemoryContactsPort(emptySet())
        assertEquals(CallerKind.Unknown(inventedUnknown), callerKind(inventedUnknown, contacts))
    }
}
