package io.github.tomiwu.callfilter.app.contacts

import android.database.Cursor
import io.github.tomiwu.callfilter.app.FakeContext
import io.github.tomiwu.callfilter.app.FakeCursor
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.phoneNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DeviceContactsPortTest {
    private val number: PhoneNumber = phoneNumber("+48000000000").getOrNull() ?: error("test number")

    @Test
    fun `a number with a row in the contacts is a contact, and the cursor closes`() {
        val cursor = FakeCursor(listOf("Alice"))
        val port = DeviceContactsPort({ true }) { _, _ -> cursor.cursor }

        assertEquals(true, port.isContact(number))
        assertEquals(1, cursor.closes)
    }

    @Test
    fun `a number with no row is not a contact`() {
        val port = DeviceContactsPort({ true }) { _, _ -> FakeCursor(emptyList()).cursor }

        assertEquals(false, port.isContact(number))
    }

    @Test
    fun `no cursor means not a contact`() {
        assertEquals(false, DeviceContactsPort({ true }) { _, _ -> null }.isContact(number))
    }

    @Test
    fun `a missing permission means not a contact, and nothing is queried`() {
        var queried = false
        val port = DeviceContactsPort({ false }) { _, _ -> null.also { queried = true } }

        assertEquals(false, port.isContact(number))
        assertEquals(false, queried)
    }

    @Test
    fun `a failing lookup means not a contact`() {
        val port = DeviceContactsPort({ true }) { _, _ -> throw IllegalStateException("boom") }

        assertEquals(false, port.isContact(number))
    }

    @Test
    fun `the context constructor reads the permission of the context`() {
        assertEquals(false, DeviceContactsPort(FakeContext()).isContact(number))
    }

    @Test
    fun `the display name is the first row`() {
        val lookup = ContactNameLookup({ true }) { _, _ -> FakeCursor(listOf("Alice", "Bob")).cursor }

        assertEquals("Alice", lookup.displayName("+48000000000"))
    }

    @Test
    fun `the display name is empty without a row, a cursor, a number or the permission`() {
        val none: (String, String) -> Cursor? = { _, _ -> null }

        assertEquals("", ContactNameLookup({ true }) { _, _ -> FakeCursor(emptyList()).cursor }.displayName("1"))
        assertEquals("", ContactNameLookup({ true }, none).displayName("1"))
        assertEquals("", ContactNameLookup({ true }, none).displayName(" "))
        assertEquals("", ContactNameLookup({ false }) { _, _ -> FakeCursor(listOf("Alice")).cursor }.displayName("1"))
    }

    @Test
    fun `a failing name lookup gives an empty name`() {
        val lookup = ContactNameLookup({ true }) { _, _ -> throw IllegalStateException("boom") }

        assertEquals("", lookup.displayName("1"))
    }

    @Test
    fun `the context constructor of the name lookup reads the permission of the context`() {
        assertEquals("", ContactNameLookup(FakeContext()).displayName("1"))
    }
}
