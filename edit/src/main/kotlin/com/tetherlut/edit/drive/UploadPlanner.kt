package com.tetherlut.edit.drive

import com.tetherlut.edit.session.Session

/** Đối chiếu [Session] với trạng thái Drive đã lưu để sinh việc cần làm. */
object UploadPlanner {
    private class Candidate(val key: String, val uri: String, val fileName: String, val savedAtMs: Long)

    /**
     * [autoUpload] = "Tự tải lên khi Lưu"; [windowStartMs] = mốc `savedAtMs` cũ nhất được tự tải lên (ảnh Lưu trước mốc
     * này không vào hàng đợi, tránh tải cả lịch sử). Ảnh nằm trong một share chưa sao chép xong ([forcedKeys]) luôn được
     * tải lên: thợ đã chủ động chọn, bất kể công tắc hay mốc thời gian.
     */
    fun plan(
        session: Session,
        state: DriveSessionState?,
        nowMs: Long,
        autoUpload: Boolean = true,
        windowStartMs: Long = Long.MIN_VALUE,
    ): List<DriveJob> {
        val forced = forcedKeys(state)

        val candidates = ArrayList<Candidate>()
        for (photo in session.photos.values) {
            val saved = photo.saved ?: continue
            candidates += Candidate("p:${photo.id}", saved.uri, photoFileName(photo.displayName), saved.savedAtMs)
        }
        for (collage in session.collages) {
            val saved = collage.saved ?: continue
            candidates += Candidate("c:${collage.id}", saved.uri, "TetherLUT_${collage.id}.jpg", saved.savedAtMs)
        }
        candidates.sortWith(compareBy<Candidate> { it.savedAtMs }.thenBy { it.key })
        val savedAtByKey = candidates.associate { it.key to it.savedAtMs }

        val uploads = ArrayList<DriveJob>()
        for (c in candidates) {
            val isForced = c.key in forced
            if (!isForced && (!autoUpload || c.savedAtMs < windowStartMs)) continue
            val item = state?.items?.get(c.key)
            if (item != null) {
                if (c.savedAtMs <= item.uploadedSavedAtMs) {
                    // Đã tải bản này; nếu bản trên Drive đã bị dọn (hết hạn) thì chỉ share mới tải lại.
                    if (item.driveId != null || !isForced) continue
                }
                if (item.failure != null && c.savedAtMs <= item.failedSavedAtMs) continue
                if (item.nextAttemptAtMs > nowMs) continue
            }
            uploads += DriveJob.Upload(session.id, c.key, c.uri, c.fileName, c.savedAtMs, item?.driveId)
        }

        val jobs = ArrayList<DriveJob>()
        if (state?.folderId == null && !(state?.deleted == true && uploads.isEmpty())) jobs += DriveJob.EnsureFolder(session.id)
        jobs += uploads

        if (state != null) {
            for (share in state.shares) {
                for (key in share.itemKeys) {
                    if (key in share.copied) continue
                    val item = state.items[key] ?: continue
                    val driveId = item.driveId ?: continue
                    val savedAt = savedAtByKey[key]
                    if (savedAt != null && item.uploadedSavedAtMs < savedAt) continue
                    jobs += DriveJob.CopyToShare(session.id, share.id, key, driveId)
                }
            }
        }
        return jobs
    }

    /** Khóa ảnh thuộc share còn chưa sao chép xong: được tải lên dù tự tải lên đang tắt hoặc ảnh cũ. */
    fun forcedKeys(state: DriveSessionState?): Set<String> {
        if (state == null || state.shares.isEmpty()) return emptySet()
        val out = HashSet<String>()
        for (share in state.shares) for (key in share.itemKeys) if (key !in share.copied) out += key
        return out
    }

    /** Tên ảnh trên Drive: tên hiển thị bỏ đuôi + `_TL.jpg` (khớp tên xuất ra thư viện). */
    internal fun photoFileName(displayName: String): String {
        val dot = displayName.lastIndexOf('.')
        val base = if (dot > 0) displayName.substring(0, dot) else displayName
        return base + "_TL.jpg"
    }
}
