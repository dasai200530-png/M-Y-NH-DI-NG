package com.tetherlut.ptp

import kotlin.test.Test
import kotlin.test.assertEquals

class SmokeTest {
    @Test
    fun versionIsExpected() {
        assertEquals("0.1.0", PTP_LIB_VERSION)
    }
}
