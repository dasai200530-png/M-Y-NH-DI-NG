package com.tetherlut.app.ui.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClientContactTest {

    @Test
    fun normalizeKeepsDigitsAndPlus() {
        assertEquals("0912345678", ClientContact.normalize(" 0912 345.678 "))
        assertEquals("+84912345678", ClientContact.normalize("+84 912-345-678"))
        assertEquals("0912345678", ClientContact.normalize("(091) 2345678"))
    }

    @Test
    fun normalizeRejectsNonPhones() {
        assertNull(ClientContact.normalize(""))
        assertNull(ClientContact.normalize("12345"))
        assertNull(ClientContact.normalize("0912abc678"))
        assertNull(ClientContact.normalize("1234567890123456"))
    }

    @Test
    fun localAndPretty() {
        assertEquals("0912345678", ClientContact.local("+84912345678"))
        assertEquals("0912 345 678", ClientContact.pretty("+84912345678"))
        assertEquals("+6512345678", ClientContact.pretty("+6512345678"))
    }

    @Test
    fun links() {
        assertEquals("https://zalo.me/0912345678", ClientContact.zaloChatLink("+84912345678"))
        assertEquals("smsto:0912345678", ClientContact.smsUri("0912345678"))
    }
}
