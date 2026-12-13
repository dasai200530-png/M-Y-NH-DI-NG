package com.tetherlut.app.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class SigningInfoTest {
    @Test
    fun sha1OfAbcIsFormattedUppercaseColonSeparated() {
        // SHA-1("abc") = a9993e364706816aba3e25717850c26c9cd0d89d
        assertEquals(
            "A9:99:3E:36:47:06:81:6A:BA:3E:25:71:78:50:C2:6C:9C:D0:D8:9D",
            SigningInfo.sha1Hex("abc".toByteArray()),
        )
    }
}
