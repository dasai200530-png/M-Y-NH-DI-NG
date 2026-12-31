package com.tetherlut.edit.session

import com.tetherlut.edit.LutRef

/**
 * "Màu cho ảnh tiếp theo": LUT gắn vào từng ảnh mới về ([Session.nextLut]), để đổi màu giữa buổi không làm đổi
 * màu các ảnh đã chụp. [Session.lutLocked] khóa lựa chọn này cho cả buổi (chống chạm nhầm).
 */
object NextLut {
    /** LUT đang hiện là "màu ảnh tiếp theo": màu đã chọn cho ảnh tiếp theo, không có thì màu của buổi. */
    fun shown(s: Session): LutRef? = s.nextLut ?: s.recipeLayer.lutId

    /** Ảnh mới về nhận màu ảnh tiếp theo (nếu đã chọn); ảnh đã có LUT riêng thì giữ nguyên. */
    fun forIncoming(s: Session, p: Photo): Photo {
        val ref = s.nextLut ?: return p
        if (p.layer.lutId != null) return p
        return p.copy(layer = p.layer.copy(lutId = ref))
    }

    /**
     * Chọn màu cho ảnh tiếp theo và áp luôn cho ảnh đang xem [currentPhotoId] (để thấy màu ngay).
     * Đang khóa thì không đổi gì.
     */
    fun choose(s: Session, ref: LutRef, currentPhotoId: String?): Session {
        if (s.lutLocked) return s
        val photos = currentPhotoId?.let { id ->
            val p = s.photos[id] ?: return@let s.photos
            s.photos + (id to p.copy(layer = p.layer.copy(lutId = ref)))
        } ?: s.photos
        return s.copy(nextLut = ref, photos = photos)
    }

    /**
     * Áp màu đang chọn cho cả buổi: đặt LUT của buổi, bỏ LUT riêng của từng ảnh và từng cảnh, bỏ tên công thức
     * (màu không còn đúng công thức). Đang khóa thì không đổi gì.
     */
    fun applyToAll(s: Session): Session {
        if (s.lutLocked) return s
        val ref = shown(s)
        val sessionLut = ref as? LutRef.Use
        return s.copy(
            recipeName = null,
            recipeLayer = s.recipeLayer.copy(lutId = sessionLut),
            scenes = s.scenes.map { it.copy(layer = it.layer.copy(lutId = null)) },
            photos = s.photos.mapValues { (_, p) -> p.copy(layer = p.layer.copy(lutId = null)) },
            nextLut = null,
        )
    }

    fun toggleLock(s: Session): Session = s.copy(lutLocked = !s.lutLocked)
}
