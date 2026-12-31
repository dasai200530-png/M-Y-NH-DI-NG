package com.tetherlut.app.beauty

import com.tetherlut.app.render.RenderKeys
import com.tetherlut.app.ui.editor.EffectsLogic
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.BeautyScope
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.CategoryMask
import com.tetherlut.edit.beauty.PersonMask
import com.tetherlut.edit.beauty.PhotoAnalysis

/**
 * Chỗ duy nhất quyết định có cần dáng người (kết quả phân tích v2) hay không (ruling R5), dùng chung cho màn sửa
 * ảnh, ảnh thu nhỏ và Lưu: [needBodies] đúng khi thông số hiệu lực có một giá trị PERSON khác mặc định (chung hoặc
 * theo từng người), hoặc Kéo chân khác 0 mà thợ chưa đặt điểm bắt đầu chân (khi đó điểm bắt đầu lấy từ hông), hoặc
 * mục "Dáng" của màn sửa đang mở ([bodiesSectionOpen], để hiện người đã phát hiện).
 */
object BeautyNeeds {
    fun needBodies(p: EditParams, bodiesSectionOpen: Boolean = false): Boolean {
        if (bodiesSectionOpen) return true
        val person = Adjust.beauty.filter { it.scope == BeautyScope.PERSON }
        if (person.any { p[it] != it.default }) return true
        if (p.people.values.any { m -> m.any { (a, v) -> a.scope == BeautyScope.PERSON && v != a.default } }) return true
        return p[Adjust.LEG_LENGTHEN] != Adjust.LEG_LENGTHEN.default && p.legStart == null
    }

    /**
     * Có cần kết quả phân tích ảnh hay không: có làm đẹp ([RenderKeys.hasBeauty]) hoặc Xóa phông ≠ 0 (cần mặt nạ
     * người). Mọi nơi quyết định tải/chạy phân tích (màn sửa, ảnh thu nhỏ, Lưu) và khóa render dùng hàm này.
     */
    fun needAnalysis(p: EditParams): Boolean = RenderKeys.hasBeauty(p) || p[Adjust.BG_BLUR] != Adjust.BG_BLUR.default

    /**
     * Mặt nạ người cho Xóa phông: lấy từ kế hoạch làm đẹp khi nó có mặt nạ da ([plan]), ngược lại dựng từ mặt nạ
     * loại của phân tích. Cùng một mặt nạ cho xem trước, ảnh thu nhỏ và Lưu. Trả null khi ảnh không có người
     * ([EffectsLogic.hasPerson] sai): mặt nạ rỗng sẽ làm mờ cả khung, nên Xóa phông phải bị bỏ qua.
     */
    fun personMask(plan: BeautyPlan?, analysis: PhotoAnalysis, category: CategoryMask): PersonMask? =
        (plan?.masks?.let { PersonMask.of(it) } ?: PersonMask.from(category, analysis.imageW, analysis.imageH))
            .takeIf { EffectsLogic.hasPerson(it) }
}
