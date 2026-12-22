package com.tetherlut.edit.video

import com.tetherlut.edit.drive.DriveShare
import com.tetherlut.edit.session.Session

sealed interface VideoSource {
    val key: String

    data class PhotoSrc(val photoId: String) : VideoSource {
        override val key: String get() = "p:$photoId"
    }

    data class CollageSrc(val collageId: String) : VideoSource {
        override val key: String get() = "c:$collageId"
    }
}

object VideoPicks {
    /** Khóa của lượt chia sẻ mới nhất, theo thứ tự [pickable], tối đa 20. */
    fun initial(pickable: List<String>, shares: List<DriveShare>): List<String> {
        val pool = pickable.toSet()
        // Lượt chia sẻ mới nhất có ít nhất một khóa chọn được (bỏ qua lượt chỉ có video).
        val newest = shares.filter { s -> s.itemKeys.any { it in pool } }.maxByOrNull { it.createdAtMs }
            ?: return emptyList()
        val chosen = newest.itemKeys.toSet()
        return pickable.filter { it in chosen }.take(VideoSpec.MAX_ITEMS)
    }

    fun resolve(session: Session, keys: List<String>): List<VideoSource> {
        val out = ArrayList<VideoSource>()
        val seen = HashSet<String>()
        for (key in keys) {
            if (out.size >= VideoSpec.MAX_ITEMS) break
            if (!seen.add(key)) continue
            when {
                key.startsWith("p:") -> {
                    val id = key.substring(2)
                    if (session.photos[id]?.saved != null) out.add(VideoSource.PhotoSrc(id))
                }
                key.startsWith("c:") -> {
                    val id = key.substring(2)
                    if (session.collages.any { it.id == id && it.saved != null }) {
                        out.add(VideoSource.CollageSrc(id))
                    }
                }
            }
        }
        return out
    }
}
