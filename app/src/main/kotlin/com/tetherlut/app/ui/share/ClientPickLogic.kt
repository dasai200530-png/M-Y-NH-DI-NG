package com.tetherlut.app.ui.share

import com.tetherlut.edit.session.Cull
import com.tetherlut.edit.drive.DriveShare
import com.tetherlut.edit.session.Session

/** Phần thuần của màn Khách chọn ảnh / QR (kiểm thử được không cần Android). */
object ClientPickLogic {
    private const val DAY_MS = 86_400_000L

    /**
     * Khóa Drive (`p:<id>` / `c:<id>`) của ảnh và ảnh ghép đã Lưu: ảnh theo thứ tự cảnh, rồi ảnh ghép theo thời gian tạo.
     * Ảnh bị bộ lọc ảnh hỏng đánh dấu vẫn hiện vì thợ đã chủ động Lưu.
     */
    fun pickable(session: Session): List<String> {
        val photoKeys = session.scenes.flatMap { it.photoIds }
            .filter { session.photos[it]?.let { p -> p.saved != null && p.cull != Cull.REJECT } == true }
            .map { "p:$it" }
        val collageKeys = session.collages
            .filter { it.saved != null }
            .sortedBy { it.createdAtMs }
            .map { "c:${it.id}" }
        return (photoKeys + collageKeys).distinct()
    }

    /** "video" khi mọi khóa là video (`v:`), ngược lại "ảnh". */
    fun itemNoun(keys: List<String>): String =
        if (keys.isNotEmpty() && keys.all { it.startsWith("v:") }) "video" else "ảnh"

    fun createDisabledReason(online: Boolean, signedIn: Boolean, selected: Int): String? = when {
        !signedIn -> "Chưa đăng nhập Google Drive"
        !online -> "Không có mạng"
        selected <= 0 -> "Chưa chọn ảnh"
        else -> null
    }

    /** (đã sao chép, tổng) trong thư mục chia sẻ. */
    fun progress(share: DriveShare): Pair<Int, Int> {
        val keys = share.itemKeys.toSet()
        return share.copied.count { it in keys } to keys.size
    }

    /** Share chưa hết hạn, mới nhất trước. Hết hạn khi `createdAtMs + ngày * 86_400_000 <= now`. */
    fun activeShares(shares: List<DriveShare>, nowMs: Long, retentionDays: Int): List<DriveShare> =
        shares.filter { it.createdAtMs + retentionDays * DAY_MS > nowMs }.sortedByDescending { it.createdAtMs }

    /** Số ngày còn lại trước khi thư mục chia sẻ tự xóa (làm tròn lên, không âm). */
    fun daysLeft(share: DriveShare, nowMs: Long, retentionDays: Int): Int {
        val left = share.createdAtMs + retentionDays * DAY_MS - nowMs
        return if (left <= 0) 0 else ((left + DAY_MS - 1) / DAY_MS).toInt()
    }

    /** Tên gói Zalo trên Android. */
    const val ZALO_PACKAGE = "com.zing.zalo"

    /**
     * Địa chỉ tệp đã Lưu (content://) của các khóa đã chọn, theo đúng thứ tự, để gửi thẳng file
     * qua Zalo / Quick Share. Bỏ qua khóa không còn hoặc chưa Lưu.
     */
    fun savedUris(session: Session, keys: List<String>): List<String> = keys.mapNotNull { key ->
        when {
            key.startsWith("p:") -> session.photos[key.substring(2)]?.saved?.uri
            key.startsWith("c:") -> session.collages.firstOrNull { it.id == key.substring(2) }?.saved?.uri
            else -> null
        }
    }.distinct()

    /** Link thư mục chia sẻ (không bao giờ chứa token). */
    fun shareLink(share: DriveShare): String =
        share.link.ifBlank { "https://drive.google.com/drive/folders/${share.folderId}" }
}
