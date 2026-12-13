package com.tetherlut.edit.session

/** Một mục đã Lưu của Buổi: [key] `p:<id>` / `c:<id>` / `v:<id>`, tên tệp trên Drive [driveFileName]. */
data class SavedItem(val key: String, val saved: SavedInfo, val driveFileName: String)

/** Nguồn duy nhất cho khóa/tên/`savedAtMs` của mục đã Lưu (ảnh, ảnh ghép, video) dùng bởi UploadPlanner và DriveSync. */
object SavedItems {
    fun all(s: Session): List<SavedItem> {
        val out = ArrayList<SavedItem>()
        for (photo in s.photos.values) {
            val saved = photo.saved ?: continue
            out += SavedItem("p:${photo.id}", saved, photoFileName(photo.displayName))
        }
        for (collage in s.collages) {
            val saved = collage.saved ?: continue
            out += SavedItem("c:${collage.id}", saved, collageFileName(collage.id))
        }
        for (video in s.videos) {
            out += SavedItem("v:${video.id}", video.saved, video.fileName)
        }
        return out
    }

    fun find(s: Session, key: String): SavedItem? {
        if (key.length < 3) return null
        val id = key.substring(2)
        return when {
            key.startsWith("p:") -> s.photos[id]?.let { p -> p.saved?.let { SavedItem(key, it, photoFileName(p.displayName)) } }
            key.startsWith("c:") -> s.collages.firstOrNull { it.id == id }?.let { c ->
                c.saved?.let { SavedItem(key, it, collageFileName(c.id)) }
            }
            key.startsWith("v:") -> s.videos.firstOrNull { it.id == id }?.let { SavedItem(key, it.saved, it.fileName) }
            else -> null
        }
    }

    /** Tên ảnh trên Drive: tên hiển thị bỏ đuôi + `_TL.jpg` (khớp tên xuất ra thư viện). */
    fun photoFileName(displayName: String): String {
        val dot = displayName.lastIndexOf('.')
        val base = if (dot > 0) displayName.substring(0, dot) else displayName
        return base + "_TL.jpg"
    }

    fun collageFileName(id: String): String = "TetherLUT_$id.jpg"

    /** Tên dự phòng cho video đã bị xóa khỏi Buổi (chỉ còn khóa `v:<id>`). */
    fun videoFallbackName(id: String): String = "TetherLUT_$id.mp4"
}
