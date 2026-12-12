package com.tetherlut.edit.template

object TemplateValidator {
    private const val MAX_PIXELS = 24_000_000L
    private val ID = Regex("[A-Za-z0-9_-]{1,64}")
    private val COLOR = Regex("#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})")
    private val SHAPES = setOf("rect", "oval", "line")
    private val ALIGNS = setOf("left", "center", "right")
    private val FONTS = setOf("sans", "serif", "script", "mono")

    /** Lỗi tiếng Việt; danh sách rỗng nghĩa là hợp lệ. [images] là tên các ảnh có trong gói. */
    fun validate(t: Template, images: Set<String>): List<String> {
        val e = mutableListOf<String>()
        if (t.format != 1) e += "Định dạng mẫu ${t.format} không được hỗ trợ."
        if (!ID.matches(t.id)) e += "Mã mẫu phải gồm chữ, số, '-' hoặc '_' (1–64 ký tự)."
        if (t.name.isBlank() || t.name.length > 60) e += "Tên mẫu không được trống và tối đa 60 ký tự."
        if (t.width !in 200..6000 || t.height !in 200..6000) e += "Kích thước mẫu phải từ 200 đến 6000 điểm ảnh."
        if (t.width.toLong() * t.height > MAX_PIXELS) e += "Khổ mẫu quá lớn: rộng × cao tối đa 24 triệu điểm ảnh (ví dụ 4000 × 6000)."
        if (t.cells.size !in 1..9) e += "Mẫu phải có từ 1 đến 9 ô ảnh."
        val slots = t.cells.map { it.slot }.toSet()
        if (t.cells.isNotEmpty() && slots != (0 until slots.size).toSet()) {
            e += "Các ô ảnh phải đánh số liên tục từ 0."
        }
        fun frame(what: String, x: Float, y: Float, w: Float, h: Float) {
            if (!(w > 0f && h > 0f)) e += "$what: chiều rộng và chiều cao phải lớn hơn 0."
            if (listOf(x, y, x + w, y + h).any { !(it >= -0.5f && it <= 1.5f) }) {
                e += "$what: khung nằm ngoài phạm vi cho phép."
            }
        }
        fun color(what: String, c: String) {
            if (!COLOR.matches(c)) e += "$what: màu '$c' không hợp lệ (cần #RRGGBB hoặc #AARRGGBB)."
        }
        fun image(what: String, name: String) {
            if (name !in images) e += "$what: thiếu ảnh '$name' trong gói."
        }
        color("Nền", t.background)
        t.backgroundImage?.let { image("Ảnh nền", it) }
        t.cells.forEachIndexed { i, c -> frame("Ô ảnh ${i + 1}", c.x, c.y, c.w, c.h) }
        t.overlays.forEachIndexed { i, o ->
            frame("Lớp phủ ${i + 1}", o.x, o.y, o.w, o.h)
            image("Lớp phủ ${i + 1}", o.image)
        }
        t.shapes.forEachIndexed { i, s ->
            frame("Hình ${i + 1}", s.x, s.y, s.w, s.h)
            color("Hình ${i + 1}", s.color)
            if (s.type !in SHAPES) e += "Hình ${i + 1}: loại '${s.type}' không hợp lệ."
        }
        val ids = HashSet<String>()
        t.texts.forEachIndexed { i, x ->
            val w = "Chữ ${i + 1}"
            frame(w, x.x, x.y, x.w, x.h)
            color(w, x.color)
            if (x.id.isBlank() || !ids.add(x.id)) e += "$w: mã chữ '${x.id}' trống hoặc bị trùng."
            if (!(x.size >= 0.005f && x.size <= 0.3f)) e += "$w: cỡ chữ phải từ 0,005 đến 0,3."
            if (x.align !in ALIGNS) e += "$w: căn lề '${x.align}' không hợp lệ."
            if (x.font !in FONTS) e += "$w: phông '${x.font}' không hợp lệ."
        }
        return e
    }
}
