package com.tetherlut.edit.beauty

import com.tetherlut.edit.EditJson
import java.security.MessageDigest
import kotlinx.serialization.Serializable

/** Kết quả phân tích một ảnh: các khuôn mặt (đã sắp trái→phải) và kích thước mặt nạ lớp. */
@Serializable
data class PhotoAnalysis(
    val version: Int = 1,
    val imageW: Int,
    val imageH: Int,
    val faces: List<FaceData>,
    val maskW: Int,
    val maskH: Int,
    /** Dáng người (đã sắp trái→phải); rỗng ở phân tích v1 hoặc khi không phát hiện được. */
    val bodies: List<BodyData> = emptyList(),
) {
    /** `"v<version>-"` + 16 ký tự hex đầu của SHA-256 của JSON; dùng làm `analysisKey`. */
    val key: String
        get() {
            val json = EditJson.encodeToString(serializer(), this)
            val digest = MessageDigest.getInstance("SHA-256").digest(json.toByteArray(Charsets.UTF_8))
            return "v$version-" + digest.take(8).joinToString("") { "%02x".format(it) }
        }

    companion object {
        /**
         * Phiên bản do bộ phân tích hiện tại ghi. Mặc định của [version] vẫn là 1 (và không được ghi ra JSON)
         * để tệp v1 cũ không có trường `version` vẫn đọc ra v1 và giữ nguyên [key].
         * v2 thêm dáng người, v3 kéo viền mặt nạ về mép ảnh ([MaskRefine]),
         * v4 tìm được người đứng xa ([FarFaces]).
         */
        const val CURRENT_VERSION = 4
    }

    /**
     * Nên phân tích lại: bản cũ mà cần dáng người, hoặc bản cũ không thấy mặt nào (bộ dò trước v4 bỏ sót mặt nhỏ).
     * Bản cũ đã có mặt thì vẫn dùng tiếp, để ảnh đã chỉnh không đổi khác đi.
     */
    fun outdated(needBodies: Boolean): Boolean = version < CURRENT_VERSION && (needBodies || faces.isEmpty())
}

/** Mỗi byte là một lớp 0..5 (0 nền, 1 tóc, 2 da cơ thể, 3 da mặt, 4 quần áo, 5 khác). */
class CategoryMask(val w: Int, val h: Int, val data: ByteArray) {
    init {
        require(data.size.toLong() == w.toLong() * h) { "mask size mismatch" }
    }
}
