package com.tetherlut.app.beauty

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BeautyNeedsTest {
    private fun p(vararg v: Pair<Adjust, Float>, legStart: Float? = null, people: Map<Int, Map<Adjust, Float>> = emptyMap()) =
        EditParams(null, mapOf(*v), people = people, legStart = legStart)

    @Test
    fun `khong can dang khi khong co gia tri nguoi hoac keo chan`() {
        assertFalse(BeautyNeeds.needBodies(EditParams.DEFAULT))
        assertFalse(BeautyNeeds.needBodies(p(Adjust.SKIN_SMOOTH to 50f, Adjust.FACE_SLIM to 30f)))
        assertFalse(BeautyNeeds.needBodies(p(Adjust.CLOTHES_SMOOTH to 40f, Adjust.EXPOSURE to 20f)))
    }

    @Test
    fun `gia tri PERSON khac mac dinh o bat ky muc nao thi can dang`() {
        assertTrue(BeautyNeeds.needBodies(p(Adjust.BODY_SLIM to 10f)))
        assertTrue(BeautyNeeds.needBodies(p(Adjust.WAIST_SLIM to 10f)))
        assertTrue(BeautyNeeds.needBodies(p(Adjust.ARM_SLIM to 10f)))
        // Chỉ đặt riêng cho người số 1.
        assertTrue(BeautyNeeds.needBodies(p(people = mapOf(1 to mapOf(Adjust.ARM_SLIM to 25f)))))
        // Đặt về 0 (mặc định) thì không cần.
        assertFalse(BeautyNeeds.needBodies(p(Adjust.BODY_SLIM to 0f, people = mapOf(0 to mapOf(Adjust.ARM_SLIM to 0f)))))
    }

    @Test
    fun `keo chan can dang chi khi chua co diem bat dau chan`() {
        assertTrue(BeautyNeeds.needBodies(p(Adjust.LEG_LENGTHEN to 30f)))
        assertFalse(BeautyNeeds.needBodies(p(Adjust.LEG_LENGTHEN to 30f, legStart = 0.6f)))
        assertFalse(BeautyNeeds.needBodies(p(legStart = null)))
    }

    @Test
    fun `mo muc Dang thi can dang du chua co gia tri`() {
        assertTrue(BeautyNeeds.needBodies(EditParams.DEFAULT, bodiesSectionOpen = true))
    }

    private fun analysis() = com.tetherlut.edit.beauty.PhotoAnalysis(
        imageW = 100, imageH = 100, faces = emptyList(), maskW = 20, maskH = 20,
    )

    @Test
    fun `personMask null khi anh khong co nguoi hoac chi vai o nhieu`() {
        val none = com.tetherlut.edit.beauty.CategoryMask(20, 20, ByteArray(400))
        assertNull(BeautyNeeds.personMask(null, analysis(), none))
        val noise = com.tetherlut.edit.beauty.CategoryMask(20, 20, ByteArray(400).also { it[210] = 1 })
        assertNull(BeautyNeeds.personMask(null, analysis(), noise))
    }

    @Test
    fun `personMask co khi co nguoi that`() {
        val person = com.tetherlut.edit.beauty.CategoryMask(20, 20, ByteArray(400) { if (it % 20 in 5..14 && it / 20 in 4..15) 1 else 0 })
        assertNotNull(BeautyNeeds.personMask(null, analysis(), person))
    }

    @Test
    fun `needAnalysis dung khi chi co xoa phong hoac lam dep, sai khi chi co hat`() {
        assertFalse(BeautyNeeds.needAnalysis(EditParams.DEFAULT))
        assertTrue(BeautyNeeds.needAnalysis(p(Adjust.BG_BLUR to 20f)))
        assertFalse(BeautyNeeds.needAnalysis(p(Adjust.GRAIN to 50f)))
        assertFalse(BeautyNeeds.needAnalysis(p(Adjust.BLOOM to 30f, Adjust.VIGNETTE to -20f, Adjust.BW to 100f)))
        assertTrue(BeautyNeeds.needAnalysis(p(Adjust.SKIN_SMOOTH to 30f)))
        assertTrue(BeautyNeeds.needAnalysis(p(Adjust.GRAIN to 50f, Adjust.BG_BLUR to 5f)))
    }
}
