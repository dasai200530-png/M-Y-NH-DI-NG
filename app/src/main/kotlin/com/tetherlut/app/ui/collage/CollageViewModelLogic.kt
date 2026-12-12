package com.tetherlut.app.ui.collage

import com.tetherlut.app.template.TemplateEntry
import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.template.Template

/** Nhóm mẫu trong màn chọn: [category] null = "Mẫu nhập" (mẫu thợ nhập từ gói .zip). */
class TemplateGroup(val category: String?, val entries: List<TemplateEntry>)

/** Cờ "còn thay đổi chưa ghi vào Buổi": đặt khi sửa, xóa khi bắt đầu ghi; [takeDirty] cho lần ghi cuối khi rời màn hình. */
class DirtyFlag {
    @Volatile private var dirty = false

    fun mark() {
        dirty = true
    }

    /** Trả cờ hiện tại và xóa nó. */
    fun takeDirty(): Boolean = dirty.also { dirty = false }

    val isDirty: Boolean get() = dirty
}

/** Phần tính toán thuần (không Android) của màn ghép và màn chọn mẫu. */
object CollageViewModelLogic {
    private val ORDER = listOf("Story", "Khung", "Photobooth")

    /** Ảnh ghép mới từ [t]: không ô nào có ảnh, chữ là chữ mặc định của mẫu. */
    fun newCollage(t: Template, id: String, nowMs: Long): Collage =
        Collage(id = id, templateId = t.id, texts = t.texts.associate { it.id to it.text }, createdAtMs = nowMs)

    /**
     * Mẫu dựng sẵn gom theo `category` (Story, Khung, Photobooth rồi nhóm lạ nếu có), mẫu nhập đứng cuối thành một
     * nhóm riêng (category null). Nhóm rỗng bị bỏ.
     */
    fun groups(entries: List<TemplateEntry>): List<TemplateGroup> {
        val builtIn = entries.filter { it.builtIn }.groupBy { it.template.category }
        val known = ORDER.filter { it in builtIn }
        val others = builtIn.keys.filter { it !in ORDER }.sorted()
        val out = (known + others).map { TemplateGroup(it, builtIn.getValue(it)) }.toMutableList()
        val imported = entries.filter { !it.builtIn }
        if (imported.isNotEmpty()) out += TemplateGroup(null, imported)
        return out
    }

    /** "Đã đổi sau khi lưu": chưa lưu lần nào, hoặc khóa hiện tại (null = mẫu không còn) khác khóa lúc lưu. */
    fun changedSinceSaved(saved: SavedInfo?, currentKey: String?): Boolean = saved == null || currentKey != saved.renderKey

    /** Ảnh của Buổi theo thứ tự cảnh; ảnh đã Lưu xếp trước (giữ thứ tự cũ trong mỗi nửa). */
    fun photoOrder(s: Session): List<String> {
        val all = s.scenes.flatMap { it.photoIds }.filter { it in s.photos }
        val (saved, rest) = all.partition { s.photos.getValue(it).saved != null }
        return saved + rest
    }
}
