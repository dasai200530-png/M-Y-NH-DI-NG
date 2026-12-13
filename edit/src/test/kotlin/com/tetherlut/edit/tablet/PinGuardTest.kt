package com.tetherlut.edit.tablet

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PinGuardTest {
    private var t = 0L
    private fun guard() = PinGuard(now = { t })

    @Test
    fun `fifth failure locks one remote for 60 seconds`() {
        val g = guard()
        repeat(4) { g.failed("a") }
        assertEquals(0L, g.lockedForMs("a"))
        g.failed("a")
        assertEquals(60_000L, g.lockedForMs("a"))
        t = 59_999
        assertEquals(1L, g.lockedForMs("a"))
        t = 60_000
        assertEquals(0L, g.lockedForMs("a"))
        repeat(4) { g.failed("a") }
        assertEquals(0L, g.lockedForMs("a"))
        g.failed("a")
        assertEquals(60_000L, g.lockedForMs("a"))
    }

    @Test
    fun `success clears the count and locks are per remote`() {
        val g = guard()
        repeat(4) { g.failed("a") }
        g.succeeded("a")
        repeat(4) { g.failed("a") }
        assertEquals(0L, g.lockedForMs("a"))
        g.failed("a")
        assertEquals(60_000L, g.lockedForMs("a"))
        assertEquals(0L, g.lockedForMs("b"))
    }

    @Test
    fun `thirty failures from many remotes lock everyone`() {
        val g = guard()
        for (i in 0 until 30) {
            t = i * 1_000L
            g.failed("ip$i")
        }
        t = 30_000
        assertEquals(30_000L, g.lockedForMs("moi"))
        t = 60_000
        assertEquals(0L, g.lockedForMs("moi"))
    }
}
