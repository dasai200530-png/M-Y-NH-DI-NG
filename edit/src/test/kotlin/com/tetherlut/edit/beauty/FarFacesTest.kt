package com.tetherlut.edit.beauty

import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FarFacesTest {
    private fun face(cx: Float, cy: Float, half: Float) = FaceData(
        FloatArray(FaceMesh.COUNT * 2) { i ->
            val a = 2 * Math.PI * (i / 2) / FaceMesh.COUNT
            if (i % 2 == 0) cx + half * Math.cos(a).toFloat() else cy + half * Math.sin(a).toFloat()
        },
    )

    private fun box(x: Int, y: Int, s: Int, score: Float = 1f) = FaceBox(x.toFloat(), y.toFloat(), s.toFloat(), s.toFloat(), score)

    @Test fun cacOPhuKinAnhVaChongNhau() {
        for ((w, h) in listOf(3000 to 2000, 2000 to 3000, 4000 to 3000, 4000 to 2250, 2600 to 2600)) {
            val tiles = FarFaces.tiles(w, h)
            assertTrue(tiles.size in 6..9, "$w x $h: ${tiles.size} ô")
            assertTrue(tiles.all { it.x >= 0 && it.y >= 0 && it.x + it.w <= w && it.y + it.h <= h })
            // Mặt nhỏ (dưới CLEAR_SHARE) ở bất kỳ đâu cũng nằm trọn trong ít nhất một ô.
            val s = (FarFaces.CLEAR_SHARE * maxOf(w, h)).toInt()
            for (y in 0..h - s step 37) for (x in 0..w - s step 37) {
                assertTrue(tiles.any { x >= it.x && y >= it.y && x + s <= it.x + it.w && y + s <= it.y + it.h }, "$w x $h: ($x,$y)")
            }
        }
        assertEquals(emptyList(), FarFaces.tiles(800, 600))
    }

    @Test fun chiDoTungOKhiChuaThayMatRo() {
        assertTrue(FarFaces.needsTiles(emptyList(), 3000, 2000))
        assertTrue(FarFaces.needsTiles(listOf(box(10, 10, 90)), 3000, 2000))
        assertFalse(FarFaces.needsTiles(listOf(box(10, 10, 90), box(500, 10, 400)), 3000, 2000))
    }

    @Test fun boTrungVaGiuKhungChac() {
        val whole = box(100, 100, 60, .9f)
        val cutByTile = FaceBox(100f, 100f, 30f, 60f, .7f)
        assertEquals(listOf(whole), FarFaces.unique(listOf(cutByTile, whole)))
        assertEquals(2, FarFaces.unique(listOf(whole, box(160, 100, 60, .8f))).size)
    }

    @Test fun chonMatBoNguoiQuaDuongVaMatDaCo() {
        val customer = box(1000, 800, 120)
        val friend = box(1200, 820, 90)
        val passerBy = box(100, 900, 25)
        assertEquals(listOf(customer, friend), FarFaces.pick(listOf(passerBy, friend, customer), emptyList(), 6))
        assertEquals(listOf(friend), FarFaces.pick(listOf(customer, friend), listOf(box(1005, 790, 125)), 6))
        // Khách đứng gần đã thấy sẵn: người nhỏ phía sau không được thêm vào.
        assertEquals(emptyList(), FarFaces.pick(listOf(friend, passerBy), listOf(box(300, 300, 700)), 6))
        assertEquals(1, FarFaces.pick(listOf(customer, friend), List(5) { box(2000 + it * 200, 100, 100) }, 6).size)
        assertEquals(emptyList(), FarFaces.pick(emptyList(), emptyList(), 6))
    }

    @Test fun catQuanhMatOMepAnhVanNamTrongAnh() {
        for (b in listOf(box(0, 0, 80), box(2950, 1950, 60), box(-10, 900, 70), box(1500, 1000, 100))) {
            for (c in listOfNotNull(FarFaces.faceCrop(b, 3000, 2000), FarFaces.personCrop(b, 3000, 2000))) {
                assertTrue(c.x >= 0 && c.y >= 0 && c.w > 0 && c.h > 0 && c.x + c.w <= 3000 && c.y + c.h <= 2000, "$b -> $c")
            }
        }
        val person = assertNotNull(FarFaces.personCrop(box(1500, 300, 100), 3000, 2000))
        assertTrue(person.y < 300 && person.y + person.h >= 300 + 750, "phải trọn từ đầu tới chân")
        assertNull(FarFaces.personCrop(box(1000, 500, 600), 3000, 2000))
    }

    @Test fun duaKetQuaVeToaDoCaAnh() {
        val crop = CropRect(1000, 500, 200, 100)
        val f = FarFaces.toImage(face(.5f, .5f, .25f), crop, 2000, 1000)
        assertEquals(.55f, f.centerX, 1e-3f)
        val b = FarFaces.boxOf(f, 2000, 1000)
        assertEquals(1050f, b.x, 2f)
        assertEquals(100f, b.w, 2f)
        assertEquals(525f, b.y, 2f)
        assertEquals(50f, b.h, 2f)
        val body = FarFaces.toImage(BodyData(FloatArray(PoseMesh.COUNT * 3) { if (it % 3 == 2) .8f else .5f }), crop, 2000, 1000)
        assertEquals(Vec2(1100f, 550f), body.point(0, 2000, 1000))
        assertTrue(body.visible(0))
        assertTrue(FarFaces.belongs(body, b, 2000, 1000))
        assertFalse(FarFaces.belongs(body, box(100, 100, 60), 2000, 1000))
    }

    @Test fun layDungMatCuaKhungChuKhongPhaiNguoiBenCanh() {
        val me = face(.5f, .5f, .02f)
        val other = face(.56f, .5f, .02f)
        val b = FarFaces.boxOf(me, 3000, 3000)
        assertEquals(me, FarFaces.bestMatch(listOf(other, me), b, 3000, 3000))
        assertNull(FarFaces.bestMatch(listOf(other), b, 3000, 3000))
    }

    @Test fun danMatNaManhLenMatNaCaAnh() {
        // Ảnh 1000 x 500: bản cũ thô, có một người to bên phải; mảnh thấy người nhỏ ở giữa mảnh.
        val base = CategoryMask(100, 50, ByteArray(5000) { if (it % 100 >= 55) 4 else 0 })
        val b = box(300, 100, 40)
        val crop = assertNotNull(FarFaces.personCrop(b, 1000, 500))
        val small = CategoryMask(64, 64, ByteArray(4096) { if (it % 64 in 28..35) 3 else 0 })
        val out = FarFaces.patched(base, 1000, 500, listOf(FarFaces.maskPatch(b, crop, small)))
        assertEquals(1000 to 500, out.w to out.h)
        fun at(x: Int, y: Int) = out.data[y * out.w + x].toInt()
        assertEquals(3, at(320, 200))
        assertEquals(0, at(280, 200))
        assertEquals(4, at(900, 200))
        // Người to lấn vào mép mảnh: mảnh không thấy cũng không được xóa.
        val near = box(400, 100, 40)
        val nearCrop = assertNotNull(FarFaces.personCrop(near, 1000, 500))
        val blind = CategoryMask(8, 8, ByteArray(64))
        val kept = FarFaces.patched(base, 1000, 500, listOf(FarFaces.maskPatch(near, nearCrop, blind)))
        assertTrue(nearCrop.x + nearCrop.w > 560)
        assertEquals(4, kept.data[200 * 1000 + 560].toInt())
        assertEquals(base, FarFaces.patched(base, 1000, 500, emptyList()))
    }

    @Test fun yunetDocDungViTri() {
        val cls = YuNet.STRIDES.map { FloatArray((640 / it) * (640 / it)) }
        val obj = cls.map { it.copyOf() }
        val bbox = cls.map { FloatArray(it.size * 4) }
        val i = 20 * 80 + 40 // bước 8: ô cột 40, hàng 20
        cls[0][i] = .9f
        obj[0][i] = .8f
        bbox[0][4 * i] = .5f
        bbox[0][4 * i + 1] = .5f
        bbox[0][4 * i + 2] = ln(4f)
        bbox[0][4 * i + 3] = ln(5f)
        cls[1][3] = .5f // dưới ngưỡng
        obj[1][3] = .5f
        val got = YuNet.decode(cls, obj, bbox, 1280, 960).single()
        assertEquals(2 * (324f - 16f), got.x, .01f)
        assertEquals(2 * (164f - 20f), got.y, .01f)
        assertEquals(64f, got.w, .01f)
        assertEquals(80f, got.h, .01f)
        assertEquals(.8485f, got.score, 1e-3f)
    }

    @Test fun yunetNhanAnhBgrVaDeDenPhanThua() {
        val argb = IntArray(100 * 50) { 0xFF000000.toInt() or (200 shl 16) or (100 shl 8) or 50 }
        val t = YuNet.input(argb, 100, 50)
        val plane = 640 * 640
        val inside = 319 * 640 + 639
        val outside = 320 * 640
        assertEquals(listOf(50f, 100f, 200f), listOf(t[inside], t[plane + inside], t[2 * plane + inside]))
        assertEquals(listOf(0f, 0f, 0f), listOf(t[outside], t[plane + outside], t[2 * plane + outside]))
    }

    @Test fun banCuKhongThayMatThiPhanTichLai() {
        fun a(version: Int, faces: List<FaceData>) =
            PhotoAnalysis(version = version, imageW = 10, imageH = 10, faces = faces, maskW = 1, maskH = 1)
        val some = listOf(face(.5f, .5f, .1f))
        assertTrue(a(3, emptyList()).outdated(needBodies = false))
        assertFalse(a(3, some).outdated(needBodies = false))
        assertTrue(a(3, some).outdated(needBodies = true))
        assertFalse(a(PhotoAnalysis.CURRENT_VERSION, emptyList()).outdated(needBodies = true))
    }
}
