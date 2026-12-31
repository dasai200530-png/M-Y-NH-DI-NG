package com.tetherlut.edit.tablet

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TabletIdleTest {
    @Test
    fun `stops only when no clients and idle long enough`() {
        assertTrue(TabletIdle.shouldStop(0, 0, 1_800_000))
        assertFalse(TabletIdle.shouldStop(0, 0, 1_799_999))
        assertFalse(TabletIdle.shouldStop(1, 0, 36_000_000))
    }
}
