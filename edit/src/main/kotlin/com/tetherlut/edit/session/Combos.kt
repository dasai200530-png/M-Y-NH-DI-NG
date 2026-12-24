package com.tetherlut.edit.session

import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef

/**
 * Combo: bộ chỉnh đã lưu (LUT + các thanh chung), một chạm là áp cho ảnh đang sửa, rồi vẫn chỉnh tay tiếp được.
 * Combo chỉ giữ phần dùng lại được cho ảnh khác: không giữ chỉnh riêng từng mặt/người, nét đẩy, chấm phục hồi,
 * vùng xóa vật hay điểm chân, vì các thứ đó gắn với một tấm ảnh.
 * Gắn combo vào ảnh mới về: xem [NextPhoto].
 */
object Combos {
    /** Combo từ những gì đang thấy trên ảnh [photoId] (công thức buổi + cảnh + ảnh). */
    fun capture(s: Session, photoId: String): EditLayer {
        val p = SessionOps.resolvedParams(s, photoId)
        return EditLayer(lutId = p.lutId?.let { LutRef.Use(it) } ?: LutRef.None, values = p.values)
    }

    /**
     * Áp [combo] cho lớp riêng của ảnh [photoId] thành một mục lịch sử. Thanh nào bậc trên (buổi, cảnh) có chỉnh
     * mà combo không có thì đưa về mặc định, để ảnh trông đúng như lúc lưu combo. Chỉnh từng mặt, nét đẩy, vùng xóa
     * của ảnh vẫn giữ.
     */
    fun apply(s: Session, photoId: String, combo: EditLayer): Session =
        SessionOps.edit(s, EditTarget.PHOTO, photoId) { layer -> withCombo(s, photoId, layer, combo) }

    private fun withCombo(s: Session, photoId: String, layer: EditLayer, combo: EditLayer): EditLayer {
        val above = s.recipeLayer.values.keys + SessionOps.sceneOf(s, photoId).layer.values.keys
        val reset = (above - combo.values.keys).associateWith { it.default }
        return layer.copy(lutId = combo.lutId ?: layer.lutId, values = reset + combo.values)
    }
}
