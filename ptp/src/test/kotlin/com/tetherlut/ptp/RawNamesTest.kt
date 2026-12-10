package com.tetherlut.ptp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RawNamesTest {
    @Test
    fun `RawNames nhan dien khong phan biet hoa thuong`() {
        assertTrue(RawNames.isRaw("img_0001.cr3"))
        assertTrue(RawNames.isJpeg("DSC_0001.JPEG"))
        assertEquals("IMG_1234", RawNames.baseName("IMG_1234.CR3"))
    }

    @Test
    fun `rawNameForSony`() {
        assertEquals("DSC01234.ARW", rawNameForSony("DSC01234.JPG"))
        assertNull(rawNameForSony("DSC01234.ARW"))
    }

    @Test
    fun `JPEG roi RAW thi ghep`() {
        val p = RawPairer({ 0L })
        p.onJpeg("k", "IMG_1234.JPG")
        assertTrue(p.ready().isEmpty())
        p.onRaw("IMG_1234.CR3")
        assertEquals(listOf<Pair<Any, String?>>("k" to "IMG_1234.CR3"), p.ready())
        assertTrue(p.ready().isEmpty())
    }

    @Test
    fun `RAW toi truoc JPEG van ghep`() {
        val p = RawPairer({ 0L })
        p.onRaw("IMG_1234.CR3")
        p.onJpeg("k", "IMG_1234.JPG")
        assertEquals(listOf<Pair<Any, String?>>("k" to "IMG_1234.CR3"), p.ready())
    }

    @Test
    fun `JPEG khong co RAW qua 2 giay thi raw null`() {
        var now = 0L
        val p = RawPairer({ now })
        p.onJpeg("k", "IMG_1.JPG")
        now = 2000
        assertTrue(p.ready().isEmpty())
        now = 2001
        assertEquals(listOf<Pair<Any, String?>>("k" to null), p.ready())
    }

    @Test
    fun `FIFO nghiem ngat JPEG dau con cho thi giu cac JPEG sau`() {
        var now = 0L
        val p = RawPairer({ now })
        p.onJpeg("A", "A.JPG")
        p.onJpeg("B", "B.JPG")
        p.onRaw("B.CR3")
        assertTrue(p.ready().isEmpty())
        now = 2001
        assertEquals(listOf<Pair<Any, String?>>("A" to null, "B" to "B.CR3"), p.ready())
    }

    @Test
    fun `RAW cu hon 60 giay bi loai`() {
        var now = 0L
        val p = RawPairer({ now })
        p.onRaw("X.CR3")
        now = 60_001
        p.onJpeg("X", "X.JPG")
        now = 62_002
        assertEquals(listOf<Pair<Any, String?>>("X" to null), p.ready())
    }

    @Test
    fun `hai JPEG giu thu tu toi`() {
        val p = RawPairer({ 0L })
        p.onJpeg(1, "A.JPG")
        p.onJpeg(2, "B.JPG")
        p.onRaw("B.CR3")
        p.onRaw("A.CR3")
        assertEquals(listOf<Pair<Any, String?>>(1 to "A.CR3", 2 to "B.CR3"), p.ready())
    }
}
