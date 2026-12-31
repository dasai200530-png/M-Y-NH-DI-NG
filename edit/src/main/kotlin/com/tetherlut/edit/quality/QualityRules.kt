package com.tetherlut.edit.quality

import com.tetherlut.edit.session.Photo
import kotlinx.serialization.Serializable
import kotlin.math.abs

enum class QualityFlag(val labelVi: String) {
    EYES_CLOSED("Nhắm mắt"),
    BLURRY("Mờ/rung"),
    DUPLICATE("Trùng"),
}

@Serializable
data class QualityInfo(val sharpness: Float, val eyesClosed: Boolean, val faces: Int, val dHash: Long)

@Serializable
data class QualityData(
    val version: Int = 1,
    val infos: Map<String, QualityInfo> = emptyMap(),
    val dismissed: Set<String> = emptySet(),
)

object QualityRules {
    const val BLUR_ABS = 30f
    const val BLUR_REL = 0.45f
    const val BURST_MS = 5000L
    const val DUP_BITS = 12

    fun flags(photos: List<Photo>, data: QualityData): Map<String, Set<QualityFlag>> {
        val result = HashMap<String, MutableSet<QualityFlag>>()
        val known = photos.filter { it.id in data.infos }
        for (p in known) {
            val info = data.infos.getValue(p.id)
            val s = result.getOrPut(p.id) { mutableSetOf() }
            if (info.eyesClosed) s += QualityFlag.EYES_CLOSED
            if (info.sharpness < BLUR_ABS) s += QualityFlag.BLURRY
        }
        // nhóm trùng: ảnh liền kề (theo giờ chụp) nối nhóm khi đủ gần về thời gian và dHash
        val sorted = known.sortedBy { it.captureTimeMs }
        var group = ArrayList<Photo>()
        fun closeGroup() {
            if (group.size >= 2) {
                val best = group.maxOfWith(compareBy<Photo> { data.infos.getValue(it.id).sharpness }.thenByDescending { it.captureTimeMs }) { it }
                val maxSharp = data.infos.getValue(best.id).sharpness
                for (p in group) {
                    val s = result.getValue(p.id)
                    if (p.id != best.id) s += QualityFlag.DUPLICATE
                    if (data.infos.getValue(p.id).sharpness < BLUR_REL * maxSharp) s += QualityFlag.BLURRY
                }
            }
            group = ArrayList()
        }
        for (p in sorted) {
            val prev = group.lastOrNull()
            if (prev != null && !joins(prev, p, data)) closeGroup()
            group.add(p)
        }
        closeGroup()
        for (id in data.dismissed) result[id]?.clear()
        return result
    }

    private fun joins(a: Photo, b: Photo, data: QualityData): Boolean =
        abs(b.captureTimeMs - a.captureTimeMs) <= BURST_MS &&
            DHash.distance(data.infos.getValue(a.id).dHash, data.infos.getValue(b.id).dHash) <= DUP_BITS
}
