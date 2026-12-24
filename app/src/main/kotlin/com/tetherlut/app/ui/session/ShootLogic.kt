package com.tetherlut.app.ui.session

import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.session.NextMode
import com.tetherlut.edit.session.NextPhoto
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.Session

/** Logic thuần của màn Chụp (test được). */
object ShootLogic {
    /** Ảnh theo thứ tự về máy, mới nhất trước (ảnh vừa chụp luôn ở đầu, kể cả khi giờ trong máy ảnh sai). */
    fun newestFirst(s: Session): List<String> =
        s.photos.values.sortedWith(compareByDescending<Photo> { it.addedAtMs }.thenByDescending { it.captureTimeMs })
            .map { it.id }

    /** Số thứ tự của ảnh trong buổi: ảnh đầu tiên là 1, nên số không đổi khi có ảnh mới. 0 = không có trong [order]. */
    fun number(order: List<String>, id: String?): Int = order.indexOf(id).let { if (it < 0) 0 else order.size - it }

    /** Dải LUT: yêu thích trước, rồi theo tên. */
    fun lutStrip(entries: List<LutEntry>): List<LutEntry> =
        entries.sortedWith(compareByDescending<LutEntry> { it.favorite }.thenBy { it.name.lowercase() })

    /**
     * Nhãn nút "như ảnh": đang theo đúng ảnh đang xem, theo một ảnh khác (kèm số), hay đã khóa. Chưa ở chế độ này thì
     * nhãn nói việc sẽ làm khi bấm.
     */
    fun likeLabel(s: Session, hero: String?, order: List<String>): String {
        if (NextPhoto.mode(s) != NextMode.LIKE_PHOTO) return LIKE_THIS
        if (s.lutLocked) return "Chỉnh đã khóa"
        val source = NextPhoto.sourceId(s)
        return if (source == null || source == hero) LIKE_THIS else "Như ảnh ${number(order, source)}"
    }

    fun comboLabel(s: Session): String =
        if (NextPhoto.mode(s) == NextMode.COMBO) s.nextComboName ?: "Combo" else "Combo"

    enum class SaveLabel(val vi: String) { SAVE("LƯU"), SAVING("Đang lưu…"), SAVED("Đã Lưu"), RESAVE("Lưu lại") }

    fun saveLabel(s: Session, id: String, saving: Set<String>, changedSinceSave: Set<String>): SaveLabel = when {
        id in saving -> SaveLabel.SAVING
        s.photos[id]?.saved == null -> SaveLabel.SAVE
        id in changedSinceSave -> SaveLabel.RESAVE
        else -> SaveLabel.SAVED
    }

    private const val LIKE_THIS = "Như ảnh này"
}
