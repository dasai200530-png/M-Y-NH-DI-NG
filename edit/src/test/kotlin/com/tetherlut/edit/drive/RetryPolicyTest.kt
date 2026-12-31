package com.tetherlut.edit.drive

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class RetryPolicyTest {
    @Test
    fun backoffDoublesAndCaps() {
        assertEquals(30_000L, RetryPolicy.nextDelayMs(1))
        assertEquals(60_000L, RetryPolicy.nextDelayMs(2))
        assertEquals(1_800_000L, RetryPolicy.nextDelayMs(20))
        assertEquals(1_800_000L, RetryPolicy.nextDelayMs(1000))
        assertEquals(30_000L, RetryPolicy.nextDelayMs(0))
    }
}
