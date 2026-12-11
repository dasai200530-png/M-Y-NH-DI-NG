package com.tetherlut.app.render

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.AdjustGroup
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.render.RenderKey
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps

/**
 * Chỗ duy nhất tính khóa render của một ảnh, dùng chung cho ảnh thu nhỏ, khóa "chưa lưu thay đổi" và
 * `PhotoExporter` (khóa ghi vào `SavedInfo.renderKey`), để các nơi luôn so được với nhau.
 */
object RenderKeys {
    /** Có ít nhất một giá trị làm đẹp khác mặc định (chung hoặc theo khuôn mặt). */
    fun hasBeauty(p: EditParams): Boolean =
        Adjust.beauty.any { p[it] != it.default } ||
            (p.faces.values + p.people.values).any { m -> m.any { (a, v) -> a.group == AdjustGroup.BEAUTY && v != a.default } }

    /**
     * `RenderKey.of(p, hash LUT, khóa phân tích)`. [analysisKey] chỉ được gọi khi có làm đẹp (nên ảnh chỉ chỉnh màu
     * không phải đọc kết quả phân tích, và khóa của chúng giữ như kế hoạch 2).
     */
    fun of(p: EditParams, luts: List<LutEntry>, analysisKey: () -> String?): String {
        val lutHash = p.lutId?.let { id -> luts.firstOrNull { it.id == id }?.contentHash }
        return RenderKey.of(p, lutHash, if (hasBeauty(p)) analysisKey() else null)
    }

    /** Khóa hiện tại của ảnh [photoId] (thông số hiệu lực đủ ba bậc). */
    fun current(s: Session, photoId: String, luts: List<LutEntry>, analysisKey: () -> String?): String =
        of(SessionOps.resolvedParams(s, photoId), luts, analysisKey)
}
