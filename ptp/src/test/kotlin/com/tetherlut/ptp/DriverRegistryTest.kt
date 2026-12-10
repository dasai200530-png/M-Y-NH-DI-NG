package com.tetherlut.ptp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class DriverRegistryTest {
    private fun brandOf(vendor: Int): String {
        val r = assertIs<DriverLookup.Supported>(DriverRegistry.lookup(vendor))
        return r.create(PtpSession(FakeTransport(), { }), { }).brand
    }

    @Test
    fun `hang duoc ho tro tao dung driver`() {
        assertEquals("Sony", brandOf(0x054C))
        assertEquals("Canon", brandOf(0x04A9))
        assertEquals("Nikon", brandOf(0x04B0))
    }

    @Test
    fun `hang khac la Unsupported`() {
        val r = assertIs<DriverLookup.Unsupported>(DriverRegistry.lookup(0x1234))
        assertEquals("Thiết bị này không phải máy ảnh được hỗ trợ", r.messageVi)
    }
}
