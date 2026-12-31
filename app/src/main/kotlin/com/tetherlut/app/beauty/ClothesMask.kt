package com.tetherlut.app.beauty

import com.tetherlut.edit.beauty.SkinMasks

object ClothesMask {
    const val NOT_FOUND_MESSAGE = "Không thấy quần áo trong ảnh"

    /**
     * Mặt nạ quần áo (lớp 4, đã làm mềm như kế hoạch làm đẹp) thành [InpaintMask] trên cùng lưới; điểm ≥ 128/255 tính là
     * quần áo. Null khi không có điểm nào.
     */
    fun from(masks: SkinMasks): InpaintMask? {
        val data = ByteArray(masks.w * masks.h)
        var any = false
        for (i in data.indices) {
            if ((masks.clothes[i].toInt() and 0xFF) >= 128) {
                data[i] = -1
                any = true
            }
        }
        return if (any) InpaintMask(masks.w, masks.h, data) else null
    }
}
