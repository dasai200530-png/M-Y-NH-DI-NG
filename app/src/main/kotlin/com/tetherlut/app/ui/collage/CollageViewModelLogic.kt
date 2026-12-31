package com.tetherlut.app.ui.collage

import com.tetherlut.app.template.TemplateEntry
import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.template.Template

/** Nhóm mẫu trong màn chọn: [category] null = "Mẫu nhập" (mẫu thợ nhập từ gói .zip). */
class TemplateGroup(val category: String?, val entries: List<TemplateEntry>)

/**
 * Theo dõi "còn thay đổi chưa ghi vào Buổi" bằng số thế hệ: mỗi lần sửa gọi [mark] (thế hệ tăng); ghi xong thế hệ nào
 * thì gọi [written] với thế hệ đó. Cờ chỉ tắt khi đã ghi tới thế hệ hiện tại, nên một lần ghi cũ (hoặc chưa xong) không
 * làm mất thay đổi mới hơn.
 */
class DirtyFlag {
    private val lock = Any()
    private var generation = 0
    private var persisted = 0

    /** Ghi nhận một thay đổi mới, trả thế hệ của nó. */
    fun mark(): Int = synchronized(lock) { ++generation }

    /** Thế hệ hiện tại: người ghi đọc nó TRƯỚC khi lấy dữ liệu cần ghi. */
    fun current(): Int = synchronized(lock) { generation }

    /** Đã ghi thành công dữ liệu của thế hệ [gen]. */
    fun written(gen: Int) = synchronized(lock) { if (gen > persisted) persisted = gen }

    val isDirty: Boolean get() = synchronized(lock) { generation > persisted }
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
