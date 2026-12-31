package com.tetherlut.edit.tablet

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LanAddressTest {
    private fun n(name: String, ip: String, up: Boolean = true, lo: Boolean = false) = NetIf(name, ip, up, lo)

    @Test
    fun `isPrivate accepts private loopback and link-local only`() {
        for (ip in listOf("10.1.2.3", "172.16.0.1", "172.31.255.255", "192.168.43.1", "127.0.0.1", "169.254.1.1")) {
            assertTrue(LanAddress.isPrivate(ip), ip)
        }
        for (ip in listOf("172.32.0.1", "100.64.0.1", "8.8.8.8", "192.0.0.4", "::1", "abc")) {
            assertFalse(LanAddress.isPrivate(ip), ip)
        }
    }

    @Test
    fun `hotspot interface wins over mobile and wifi`() {
        val mobile = n("rmnet_data0", "100.70.1.2")
        val wlan = n("wlan0", "192.168.1.20")
        assertEquals("ap0", LanAddress.pick(listOf(mobile, wlan, n("ap0", "192.168.43.1")))?.name)
        assertEquals("swlan0", LanAddress.pick(listOf(wlan, n("swlan0", "10.0.0.1")))?.name)
        assertEquals("wlan0", LanAddress.pick(listOf(wlan))?.name)
    }

    @Test
    fun `unusable interfaces give null`() {
        assertNull(LanAddress.pick(listOf(n("lo", "127.0.0.1", lo = true))))
        assertNull(LanAddress.pick(listOf(n("wlan0", "192.168.1.2", up = false))))
        for (name in listOf("rmnet0", "ccmni0", "tun0", "v4-rmnet0")) {
            assertNull(LanAddress.pick(listOf(n(name, "10.1.1.1"))), name)
        }
        assertNull(LanAddress.pick(listOf(n("wlan0", "100.64.0.5"))))
        assertNull(LanAddress.pick(listOf(n("wlan0", "169.254.3.3"))))
        assertNull(LanAddress.pick(emptyList()))
    }

    @Test
    fun `url has scheme host port and trailing slash`() {
        assertEquals("http://192.168.43.1:8765/", LanAddress.url("192.168.43.1", 8765))
    }
}
