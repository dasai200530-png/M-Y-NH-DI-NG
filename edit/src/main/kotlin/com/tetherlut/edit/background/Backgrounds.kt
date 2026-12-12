package com.tetherlut.edit.background

/** Một nền dựng sẵn: chuyển màu dọc từ [top] (hàng đầu) xuống [bottom] (hàng cuối), ARGB đục. */
data class BuiltInBackground(val id: String, val nameVi: String, val top: Int, val bottom: Int)

object Backgrounds {
    /** Đúng 6 nền; "trang" cũng là nền của nút "Xóa nền". */
    val builtIn: List<BuiltInBackground> = listOf(
        BuiltInBackground("trang", "Trắng", 0xFFF5F5F5.toInt(), 0xFFF5F5F5.toInt()),
        BuiltInBackground("xam", "Xám studio", 0xFFB8B8B8.toInt(), 0xFF6E6E6E.toInt()),
        BuiltInBackground("kem", "Kem", 0xFFF3E7D3.toInt(), 0xFFE2CFB0.toInt()),
        BuiltInBackground("xanh", "Xanh pastel", 0xFFD6E9F5.toInt(), 0xFFA9CCE3.toInt()),
        BuiltInBackground("hong", "Hồng pastel", 0xFFF8DDE3.toInt(), 0xFFEDB9C4.toInt()),
        BuiltInBackground("den", "Đen", 0xFF1E1E1E.toInt(), 0xFF050505.toInt()),
    )

    /** Nền của "Xóa nền". */
    val remove: BuiltInBackground get() = builtIn.first { it.id == "trang" }
}
