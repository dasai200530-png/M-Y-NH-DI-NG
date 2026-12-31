package com.tetherlut.edit.tablet

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.SecureRandom

class TabletAuthStoreTest {
    @TempDir
    lateinit var dir: File

    private fun rnd(seed: Long): SecureRandom {
        val r = SecureRandom.getInstance("SHA1PRNG")
        r.setSeed(seed)
        return r
    }

    private fun store(seed: Long = 7L, log: (String) -> Unit = {}) =
        TabletAuthStore(File(dir, "tablet.json"), rnd(seed), log)

    @Test
    fun `creates a pin file and reuses it`() {
        val s = store()
        val pin = s.state().pin
        assertTrue(Regex("^[0-9]{6}$").matches(pin))
        assertTrue(File(dir, "tablet.json").exists())
        assertEquals(pin, store(seed = 99L).state().pin)
    }

    @Test
    fun `tokens are hex and only the newest eight survive`() {
        val s = store()
        val first = s.issueToken()
        assertTrue(Regex("^[0-9a-f]{32}$").matches(first))
        assertTrue(s.isValid(first))
        assertFalse(s.isValid(null))
        assertFalse(s.isValid(""))
        assertFalse(s.isValid("x"))
        val more = List(8) { s.issueToken() }
        assertFalse(s.isValid(first))
        assertTrue(more.all { s.isValid(it) })
        assertTrue(store(seed = 3L).isValid(more.last()))
    }

    @Test
    fun `resetPin changes the pin and revokes tokens`() {
        val s = store()
        val oldPin = s.state().pin
        val token = s.issueToken()
        val next = s.resetPin()
        assertNotEquals(oldPin, next.pin)
        assertFalse(s.isValid(token))
        assertEquals(next.pin, store(seed = 5L).state().pin)
    }

    @Test
    fun `corrupt file gives a fresh pin without throwing or logging secrets`() {
        val logs = mutableListOf<String>()
        File(dir, "tablet.json").writeText("{")
        val s = store(log = { logs.add(it) })
        val pin = s.state().pin
        assertTrue(Regex("^[0-9]{6}$").matches(pin))
        assertTrue(s.state().tokens.isEmpty())
        assertTrue(logs.isNotEmpty())
        assertTrue(logs.none { it.contains(pin) })
    }

    @Test
    fun `malformed pin gives a fresh pin`() {
        File(dir, "tablet.json").writeText("""{"pin":"12ab"}""")
        val s = store()
        assertTrue(Regex("^[0-9]{6}$").matches(s.state().pin))
    }
}
