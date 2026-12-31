package com.tetherlut.app.beauty

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.BeautyScope
import com.tetherlut.edit.EditParams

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
}
