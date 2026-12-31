package com.tetherlut.app.beauty

import com.tetherlut.edit.beauty.SkinMasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ClothesMaskTest {
    private fun masks(clothes: ByteArray) =
        SkinMasks(4, 2, ByteArray(8), ByteArray(8), ByteArray(8), ByteArray(8), clothes)

    @Test fun `khong co quan ao thi null`() {
        assertNull(ClothesMask.from(masks(ByteArray(8) { 100 })))
    }

    @Test fun `diem tu 128 tro len thanh mat na 0 hoac 255`() {
        val m = ClothesMask.from(masks(byteArrayOf(0, 127, 128.toByte(), -1, 0, 0, 200.toByte(), 0)))
        assertNotNull(m)
        assertEquals(4, m!!.w)
        assertEquals(2, m.h)
        assertEquals(listOf(0, 0, -1, -1, 0, 0, -1, 0), m.data.map { it.toInt() })
    }
}
