package com.tetherlut.app.render

import com.tetherlut.app.beauty.BeautyNeeds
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
    /**
     * Có cần làm đẹp (kế hoạch + lượt GPU): một giá trị làm đẹp khác mặc định (chung, theo mặt hoặc theo người, gồm
     * Kéo chân và Là phẳng áo), hoặc có nét cọ đẩy / chấm khôi phục. Mảnh vá và điểm bắt đầu chân thì không tính
     * (mảnh vá đổi ảnh nguồn, không qua kế hoạch; điểm bắt đầu chân chỉ có nghĩa khi Kéo chân khác 0).
     */
    fun hasBeauty(p: EditParams): Boolean =
        Adjust.beauty.any { p[it] != it.default } ||
            (p.faces.values + p.people.values).any { m -> m.any { (a, v) -> a.group == AdjustGroup.BEAUTY && v != a.default } } ||
            p.pushes.isNotEmpty() || p.restores.isNotEmpty()

    /**
     * `RenderKey.of(p, hash LUT, khóa phân tích)`. [analysisKey] chỉ được gọi khi cần phân tích
     * ([BeautyNeeds.needAnalysis]: có làm đẹp hoặc Xóa phông), nên ảnh chỉ chỉnh màu hay chỉ có hiệu ứng khác không
     * phải đọc kết quả phân tích, và khóa của chúng giữ như trước.
     */
    fun of(p: EditParams, luts: List<LutEntry>, logoKey: String? = null, analysisKey: () -> String?): String {
        val lutHash = p.lutId?.let { id -> luts.firstOrNull { it.id == id }?.contentHash }
        val key = RenderKey.of(p, lutHash, if (BeautyNeeds.needAnalysis(p)) analysisKey() else null)
        return if (logoKey != null) "$key;$logoKey" else key
    }

    /**
     * Khóa phân tích ghi vào `saved.renderKey` sau khi Lưu: bỏ khi lượt làm đẹp đã bị bỏ ([beautyDropped]) mà mặt nạ người
     * cũng không được dùng ([personUsed] = false); còn dùng mặt nạ (Xóa phông) thì giữ để ảnh không bị coi là "đã đổi" mãi.
     */
    fun savedAnalysisKey(beautyDropped: Boolean, personUsed: Boolean, analysisKey: String?): String? =
        if (beautyDropped && !personUsed) null else analysisKey

    /** Khóa hiện tại của ảnh [photoId] (thông số hiệu lực đủ ba bậc); [logoKey] = `LogoLayout.key` của cài đặt. */
    fun current(s: Session, photoId: String, luts: List<LutEntry>, logoKey: String? = null, analysisKey: () -> String?): String =
        of(SessionOps.resolvedParams(s, photoId), luts, logoKey, analysisKey)
}
