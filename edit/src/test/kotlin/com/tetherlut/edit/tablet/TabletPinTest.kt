package com.tetherlut.edit.tablet

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.security.SecureRandom

class TabletPinTest {
    @Test
    fun `generate gives six digits and keeps leading zeros`() {
        val r = SecureRandom.getInstance("SHA1PRNG")
        r.setSeed(1L)
        val re = Regex("^[0-9]{6}$")
        val pins = List(1000) { TabletPin.generate(r) }
        assertTrue(pins.all { re.matches(it) })
        assertTrue(pins.any { it.startsWith("0") })
    }

    @Test
    fun `matches trims and demands six ascii digits`() {
        assertTrue(TabletPin.matches("012345", " 012345 "))
        assertFalse(TabletPin.matches("012345", "12345"))
        assertFalse(TabletPin.matches("012345", "01234５"))
        assertFalse(TabletPin.matches("012345", "abcdef"))
        assertFalse(TabletPin.matches("012345", ""))
        assertFalse(TabletPin.matches("012345", "012346"))
        assertEquals(6, TabletPin.LENGTH)
    }
}
