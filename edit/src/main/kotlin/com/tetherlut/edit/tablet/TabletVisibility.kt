package com.tetherlut.edit.tablet

import com.tetherlut.edit.session.Cull
import com.tetherlut.edit.quality.QualityFlag
import com.tetherlut.edit.session.Session

/** Quy tắc ảnh nào hiện trên máy tính bảng. */
object TabletVisibility {

    /**
     * Giữ thứ tự [pickable]; bỏ khóa không có trong buổi hoặc chưa Lưu.
     * [hideFlagged] chỉ ẩn ảnh (`p:`) có cờ chất lượng; ảnh ghép (`c:`) không bao giờ bị ẩn.
     */
    fun items(
        session: Session,
        pickable: List<String>,
        flags: Map<String, Set<QualityFlag>>,
        hideFlagged: Boolean,
    ): List<TabletItem> {
        val out = ArrayList<TabletItem>(pickable.size)
        for (key in pickable) {
            when {
                key.startsWith("p:") -> {
                    val id = key.substring(2)
                    val saved = session.photos[id]?.saved ?: continue
                    if (session.photos[id]?.cull == Cull.REJECT) continue
                    if (hideFlagged && !flags[id].isNullOrEmpty()) continue
                    out.add(TabletItem(key, saved.savedAtMs))
                }
                key.startsWith("c:") -> {
                    val id = key.substring(2)
                    val saved = session.collages.firstOrNull { it.id == id }?.saved ?: continue
                    out.add(TabletItem(key, saved.savedAtMs))
                }
            }
        }
        return out
    }
}
