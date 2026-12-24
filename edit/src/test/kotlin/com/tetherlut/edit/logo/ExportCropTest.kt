package com.tetherlut.edit.logo

import com.tetherlut.edit.store.LogoSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExportCropTest {
    @Test
    fun `original keeps the whole photo`() {
        assertNull(ExportCropLayout.rect(6000, 4000, ExportCrop.ORIGINAL))
    }

    @Test
    fun `portrait 2 to 3 crops top and bottom for 4 to 5`() {
        // 4000x6000 -> 4000x5000, cắt 500 trên và dưới
        assertEquals(LogoRect(0, 500, 4000, 5000), ExportCropLayout.rect(4000, 6000, ExportCrop.FOUR_FIVE))
    }

    @Test
    fun `portrait 2 to 3 crops the sides for 9 to 16`() {
        // 4000x6000 -> 3375x6000
        assertEquals(LogoRect(312, 0, 3375, 6000), ExportCropLayout.rect(4000, 6000, ExportCrop.NINE_SIXTEEN))
    }

    @Test
    fun `landscape uses the turned ratio`() {
        // 6000x4000 với 4:5 -> 5:4 -> 5000x4000
        assertEquals(LogoRect(500, 0, 5000, 4000), ExportCropLayout.rect(6000, 4000, ExportCrop.FOUR_FIVE))
        // 6000x4000 với 9:16 -> 16:9 -> 6000x3375
        assertEquals(LogoRect(0, 312, 6000, 3375), ExportCropLayout.rect(6000, 4000, ExportCrop.NINE_SIXTEEN))
    }

    @Test
    fun `a photo already at the ratio is not cropped`() {
        assertNull(ExportCropLayout.rect(1080, 1350, ExportCrop.FOUR_FIVE))
        assertNull(ExportCropLayout.rect(1080, 1920, ExportCrop.NINE_SIXTEEN))
    }

    @Test
    fun `photo key joins crop and logo and is null when nothing applies`() {
        val plain = LogoSettings()
        assertNull(LogoLayout.photoKey(plain))
        assertEquals("crop=FOUR_FIVE", LogoLayout.photoKey(plain.copy(crop = ExportCrop.FOUR_FIVE)))
        val withLogo = plain.copy(onSave = true, fileHash = "abc", crop = ExportCrop.NINE_SIXTEEN)
        assertEquals("crop=NINE_SIXTEEN;" + LogoLayout.key(withLogo), LogoLayout.photoKey(withLogo))
        // Logo bật nhưng in hỏng: chỉ còn khóa khung cắt
        assertEquals("crop=NINE_SIXTEEN", LogoLayout.photoKey(withLogo, logoKey = null))
    }
}
